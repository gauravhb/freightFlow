package com.freightflow.extension;

import com.freightflow.common.Ist;
import com.freightflow.ewb.GspClient;
import com.freightflow.ewb.MockGspClient;
import com.freightflow.ewb.Validity;
import com.freightflow.rail.RailService;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/auto-extend.md */
class ExtensionApiIT extends ApiIT {
    static final LocalDate D17 = LocalDate.of(2026, 12, 17);
    /** 200 km EWB generated on 16 Dec: expires 17 Dec 23:59 IST; window 15:59 – 07:59 (18 Dec). */
    static final Instant EXPIRY = Ist.endOfDay(D17);

    @Autowired ExtensionService extensions;
    @Autowired RailService rail;
    @Autowired com.freightflow.location.LocationService locations;

    private long bookShortEwb(Api a) { return bookShortEwb(a, 200); }

    /** EWB valid for 1 day (expires 17 Dec 23:59) that declares {@code declaredKm}. */
    private long bookShortEwb(Api a, int declaredKm) {
        String no = ewbNo();
        gsp.register(new GspClient.EwbInfo(no, T0.minusSeconds(2400), Validity.expiry(T0.minusSeconds(2400), 200), declaredKm,
                "27AAPCR0094M1ZR", "Relink", new GspClient.Party("Kaveri Agro Exports", "06AAKCK1234L1Z5", "Kundli, HR", "Haryana", "131028"),
                new GspClient.Party("Metro Foods", "08AABCM9876N1Z2", "Kota, RJ", "Rajasthan", "324005"), "INV/26-27/7788", D17.minusDays(2),
                1_500_000_00L, "Basmati rice", "1006", 400));
        var body = bookingBody(no, containerNo());
        return expectOk(a.post("/api/v1/bookings", body)).at("/booking/id").asLong();
    }

    private Instant expiry(long id) {
        return db.sql("select expires_at from ewb where booking_id=?").param(id).query(java.sql.Timestamp.class).single().toInstant();
    }

    @Test
    @DisplayName("EXT-IT-01 / EXT-002, EXT-006 nothing before the window opens; filed once inside it")
    void window() {
        Api a = neha();
        long id = bookShortEwb(a);
        assertThat(expiry(id)).isEqualTo(EXPIRY);
        clock.setFixed(Ist.at(D17, 15, 58));
        assertThat(extensions.runEngine()).isZero();
        clock.setFixed(Ist.at(D17, 15, 59));
        assertThat(extensions.runEngine()).isEqualTo(1);
        assertThat(extensions.runEngine()).isZero();
        assertThat(count("select count(*) from ewb_extension")).isEqualTo(1);
        assertThat(gsp.calls(MockGspClient.Op.EXTEND)).isEqualTo(1);
    }

    @Test
    @DisplayName("EXT-IT-02 / EXT-003 new validity = 1 day per 200 km of remaining distance, ending 23:59 IST")
    void newValidity() {
        Api a = neha();
        long id = bookShortEwb(a, 900); // First mile, DLIB→MLGC: 38 + 564 + 42 = 644 km (under the EWB's 900) → 4 days
        clock.setFixed(Ist.at(D17, 20, 0));
        extensions.runEngine();
        assertThat(expiry(id)).isEqualTo(Ist.endOfDay(D17.plusDays(4)));
        var log = a.get("/api/v1/bookings/" + id).body().at("/ewb/extensions/0");
        assertThat(log.path("remainingKm").asInt()).isEqualTo(644);
        assertThat(log.path("reason").asText()).isEqualTo("In transit");
        assertThat(log.path("filedBy").asText()).isEqualTo("Auto-extend engine");
    }

    @Test
    @DisplayName("EXT-IT-03 / EXT-004 filed from the container's current place; reason Transshipment on rail")
    void fromPlace() {
        Api a = neha();
        long id = bookShortEwb(a);
        expectOk(a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851")));
        clock.setFixed(Ist.at(D17, 16, 0));
        rail.pollRunning();
        String place = db.sql("select place from location_event where booking_id=? order by event_at desc, id desc limit 1")
                .param(id).query(String.class).single();
        extensions.runEngine();
        var x = a.get("/api/v1/bookings/" + id).body().at("/ewb/extensions/0");
        assertThat(x.path("fromPlace").asText()).isEqualTo(place).isNotEqualTo("Kundli, HR");
        assertThat(x.path("reason").asText()).isEqualTo("Transshipment");
        assertThat(x.path("remainingKm").asInt()).isLessThan(564 + 42).isGreaterThan(42);
    }

    @Test
    @DisplayName("EXT-IT-04 / EXT-007 auto-extend off: the engine skips it and the status says so")
    void autoOff() {
        Api a = neha();
        long id = bookShortEwb(a);
        expectOk(a.patch("/api/v1/bookings/" + id + "/ewb", Map.of("autoExtend", false)));
        clock.setFixed(Ist.at(D17, 18, 0));
        assertThat(extensions.runEngine()).isZero();
        var up = a.get("/api/v1/extensions/upcoming").body().get(0);
        assertThat(up.path("status").asText()).isEqualTo("Window open · auto-extend off");
        assertThat(up.path("autoExtend").asBoolean()).isFalse();
        // a person can still extend manually inside the window
        assertThat(a.post("/api/v1/bookings/" + id + "/ewb/extend", Map.of()).status()).isEqualTo(200);
        assertThat(count("select count(*) from ewb_extension where filed_by='Neha Kulkarni'")).isEqualTo(1);
    }

    @Test
    @DisplayName("EXT-IT-05 / EXT-008 a rejection turns EWB expiring red; Retry files it and clears the exception")
    void failedThenRetry() {
        Api a = neha();
        long id = bookShortEwb(a);
        gsp.failNext(MockGspClient.Op.EXTEND, MockGspClient.Failure.REJECT, 1);
        clock.setFixed(Ist.at(D17, 18, 0));
        assertThat(extensions.runEngine()).isZero();
        var exc = a.get("/api/v1/exceptions").body();
        assertThat(exc.size()).isEqualTo(1);
        assertThat(exc.get(0).path("type").asText()).isEqualTo("EXPIRING");
        assertThat(exc.get(0).path("tone").asText()).isEqualTo("r");
        assertThat(exc.get(0).path("action").asText()).isEqualTo("Retry extension");
        assertThat(extensions.runEngine()).isZero(); // no more automatic tries after a rejection
        assertThat(gsp.calls(MockGspClient.Op.EXTEND)).isEqualTo(1);

        Api.Res retry = a.post("/api/v1/bookings/" + id + "/ewb/extend", Map.of());
        assertThat(retry.status()).isEqualTo(200);
        assertThat(a.get("/api/v1/exceptions").body().size()).isZero();
        assertThat(expiry(id)).isAfter(EXPIRY);
    }

    @Test
    @DisplayName("EXT-008 transient failures are retried by the engine up to 3 times, then flagged")
    void transientThreeTimes() {
        Api a = neha();
        bookShortEwb(a);
        gsp.failNext(MockGspClient.Op.EXTEND, MockGspClient.Failure.TRANSIENT, 5);
        clock.setFixed(Ist.at(D17, 16, 0));
        for (int i = 0; i < 5; i++) {
            extensions.runEngine();
            clock.advance(java.time.Duration.ofMinutes(15));
        }
        assertThat(gsp.calls(MockGspClient.Op.EXTEND)).isEqualTo(3);
        var x = a.get("/api/v1/exceptions?type=EXPIRING").body();
        assertThat(x.size()).isEqualTo(1);
        assertThat(x.get(0).path("tone").asText()).isEqualTo("r");
    }

    @Test
    @DisplayName("EXT-IT-06 / EXT-010 a later engine pass in the same window never files twice")
    void restartSafe() {
        Api a = neha();
        long id = bookShortEwb(a);
        clock.setFixed(Ist.at(D17, 23, 0));
        extensions.runEngine();
        clock.setFixed(Ist.at(D17.plusDays(1), 3, 0)); // still within the old window; e.g. after a restart
        extensions.runEngine();
        assertThat(count("select count(*) from ewb_extension e join ewb w on w.id=e.ewb_id where w.booking_id=?", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("EXT-006 manual extension outside the window is refused")
    void manualOutsideWindow() {
        Api a = neha();
        long id = bookShortEwb(a);
        Api.Res r = a.post("/api/v1/bookings/" + id + "/ewb/extend", Map.of());
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("OUTSIDE_WINDOW");
    }

    @Test
    @DisplayName("EXT-011 delivered bookings are never extended; EXT-009 log endpoint")
    void deliveredAndLog() {
        Api a = neha();
        long id = bookShortEwb(a);
        clock.setFixed(Ist.at(D17, 17, 0));
        extensions.runEngine();
        var log = a.get("/api/v1/extensions/log").body();
        assertThat(log.size()).isEqualTo(1);
        assertThat(log.get(0).path("bookingId").asLong()).isEqualTo(id);
        db.sql("update booking set stage='delivered', delivered_at=now() where id=?").param(id).update();
        clock.setFixed(Ist.endOfDay(D17.plusDays(4)).minusSeconds(3600));
        assertThat(extensions.runEngine()).isZero();
    }

    @Test
    @DisplayName("EXT-IT-07 / EXT-003 remaining distance is capped at the EWB's declared distance")
    void capAtDeclaredDistance() {
        Api a = neha();
        long id = bookShortEwb(a, 300); // computed 644 km from the first mile, EWB declares 300
        clock.setFixed(Ist.at(D17, 20, 0));
        assertThat(extensions.runEngine()).isEqualTo(1);
        var log = a.get("/api/v1/bookings/" + id).body().at("/ewb/extensions/0");
        assertThat(log.path("remainingKm").asInt()).isEqualTo(300);
        assertThat(expiry(id)).isEqualTo(Ist.endOfDay(D17.plusDays(2)));
        assertThat(gsp.requests(GspClient.ExtendRequest.class).get(0).remainingKm()).isEqualTo(300);
    }

    @Test
    @DisplayName("EXT-IT-08 / EXT-012 truck leg: place, state, PIN, reason 99 and the vehicle number")
    void requestOnTruck() {
        Api a = neha();
        bookShortEwb(a);
        clock.setFixed(Ist.at(D17, 18, 0));
        assertThat(extensions.runEngine()).isEqualTo(1);
        var r = gsp.requests(GspClient.ExtendRequest.class).get(0);
        assertThat(r.fromPlace()).isEqualTo("Kundli, HR");
        assertThat(r.fromState()).isEqualTo("Haryana");
        assertThat(r.fromPin()).isEqualTo("131028");
        assertThat(r.consignmentStatus()).isEqualTo("M");
        assertThat(r.transMode()).isEqualTo("ROAD");
        assertThat(r.vehicleNo()).isEqualTo("HR 55 AB 1234");
        assertThat(r.reasonCode()).isEqualTo("99");
        assertThat(count("select count(*) from ewb_extension where from_pin='131028' and reason_code='99' and doc_no='HR 55 AB 1234'")).isEqualTo(1);
    }

    @Test
    @DisplayName("EXT-IT-08 / EXT-012 on rail: mode Rail, the rail document number, reason 4 Transshipment")
    void requestOnRail() {
        Api a = neha();
        long id = bookShortEwb(a);
        expectOk(a.post("/api/v1/bookings/" + id + "/gate-in", Map.of()));
        expectOk(a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851")));
        clock.setFixed(Ist.at(D17, 18, 0));
        rail.pollRunning();
        assertThat(extensions.runEngine()).isEqualTo(1);
        var r = gsp.requests(GspClient.ExtendRequest.class).get(0);
        assertThat(r.transMode()).isEqualTo("RAIL");
        assertThat(r.transDocNo()).isEqualTo("FDLIB282000012");
        assertThat(r.reasonCode()).isEqualTo("4");
        assertThat(r.fromPin()).matches("\\d{6}");
        assertThat(r.fromState()).isNotBlank();
    }

    @Test
    @DisplayName("EXT-012 a current place without PIN falls back to the latest place that has one, and says so")
    void pinFallback() {
        Api a = neha();
        long id = bookShortEwb(a);
        clock.setFixed(Ist.at(D17, 12, 0));
        locations.add(1, id, "Dhaba near NH48", "OPS", clock.instant(), "Driver call", "Test");
        clock.setFixed(Ist.at(D17, 18, 0));
        assertThat(extensions.runEngine()).isEqualTo(1);
        var r = gsp.requests(GspClient.ExtendRequest.class).get(0);
        assertThat(r.fromPlace()).isEqualTo("Kundli, HR");
        assertThat(r.fromPin()).isEqualTo("131028");
        assertThat(r.remarks()).contains("No PIN for Dhaba near NH48");
    }
}
