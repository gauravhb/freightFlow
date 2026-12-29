package com.freightflow.exception;

import com.freightflow.common.Ist;
import com.freightflow.ewb.GspClient;
import com.freightflow.ewb.MockGspClient;
import com.freightflow.extension.ExtensionService;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/exceptions.md EXC-002..EXC-008, EXC-013, EXC-015 (the 29 Dec types). */
class ExceptionTypesApiIT extends ApiIT {
    static final LocalDate D17 = LocalDate.of(2026, 12, 17), D18 = LocalDate.of(2026, 12, 18);
    @Autowired ExtensionService extensions;

    private com.fasterxml.jackson.databind.JsonNode of(Api a, String type) {
        return a.get("/api/v1/exceptions?type=" + type).body();
    }

    @Test
    @DisplayName("EXC-IT-04 / EXC-002 EWB expiring <24 h is amber; a failed extension turns it red; retry clears it")
    void expiring() {
        Api a = neha();
        long id = bookEwb(a, shortEwb(200), null); // expires 17 Dec 23:59
        assertThat(of(a, "EXPIRING").size()).isZero();
        clock.setFixed(Ist.at(D17, 1, 0));
        var x = of(a, "EXPIRING").get(0);
        assertThat(x.path("tone").asText()).isEqualTo("a");
        assertThat(x.path("ackable").asBoolean()).isTrue();
        assertThat(x.path("detail").asText()).contains("auto-extend files from 17 Dec 2026");
        assertThat(x.path("since").asText()).isEqualTo(Ist.endOfDay(D17).minus(Duration.ofHours(24)).toString());

        gsp.failNext(MockGspClient.Op.EXTEND, MockGspClient.Failure.REJECT, 1);
        clock.setFixed(Ist.at(D17, 16, 0));
        extensions.runEngine();
        x = of(a, "EXPIRING").get(0);
        assertThat(x.path("tone").asText()).isEqualTo("r");
        assertThat(x.path("action").asText()).isEqualTo("Retry extension");
        assertThat(x.path("ackable").asBoolean()).isFalse();
        expectOk(a.post("/api/v1/bookings/" + id + "/ewb/extend", Map.of()));
        assertThat(of(a, "EXPIRING").size()).isZero();
    }

    @Test
    @DisplayName("EXC-IT-05 / EXC-003, EXC-004 window open with auto-extend off; lapsed once the window closes")
    void windowOffAndLapsed() {
        Api a = neha();
        long off = bookEwb(a, shortEwb(200), null);
        long lapse = bookEwb(a, shortEwb(200), null);
        for (long id : List.of(off, lapse)) expectOk(a.patch("/api/v1/bookings/" + id + "/ewb", Map.of("autoExtend", false)));
        clock.setFixed(Ist.at(D17, 16, 0));
        var w = of(a, "WINDOW_OFF");
        assertThat(w.size()).isEqualTo(2);
        assertThat(w.get(0).path("action").asText()).isEqualTo("Extend now");
        assertThat(of(a, "EXPIRING").size()).isZero(); // not listed twice
        expectOk(a.post("/api/v1/bookings/" + off + "/ewb/extend", Map.of()));
        assertThat(of(a, "WINDOW_OFF").size()).isEqualTo(1);

        clock.setFixed(Ist.at(D18, 8, 0)); // window closed 07:59
        var l = of(a, "LAPSED");
        assertThat(l.size()).isEqualTo(1);
        assertThat(l.get(0).path("bookingId").asLong()).isEqualTo(lapse);
        assertThat(l.get(0).path("ackable").asBoolean()).isTrue();
        assertThat(a.post("/api/v1/bookings/" + lapse + "/ewb/extend", Map.of()).code()).isEqualTo("OUTSIDE_WINDOW");
        expectOk(a.post("/api/v1/exceptions/ack", Map.of("keys", List.of(l.get(0).path("key").asText()))));
        assertThat(of(a, "LAPSED").size()).isZero();
    }

    @Test
    @DisplayName("EXC-IT-06 / EXC-005 on a truck with no location for 48 h is stale; adding a location clears it")
    void staleOnTruck() {
        Api a = neha();
        long id = book(a);
        clock.advance(Duration.ofHours(47));
        assertThat(of(a, "STALE").size()).isZero();
        clock.advance(Duration.ofHours(2));
        var s = of(a, "STALE");
        assertThat(s.size()).isEqualTo(1);
        assertThat(s.get(0).path("action").asText()).isEqualTo("Add location");
        assertThat(s.get(0).path("detail").asText()).startsWith("No location for 49h");
        expectOk(a.post("/api/v1/bookings/" + id + "/locations",
                Map.of("place", "NH48 near Rewari", "state", "Haryana", "pin", "123401")));
        assertThat(of(a, "STALE").size()).isZero();
    }

    @Test
    @DisplayName("EXC-IT-06 / EXC-005 waiting at a terminal for 49 h is not stale; only dwell is raised")
    void notStaleAtTerminal() {
        Api a = neha();
        bookAtTerminal(a);
        clock.advance(Duration.ofHours(49));
        assertThat(of(a, "STALE").size()).isZero();
        assertThat(of(a, "DWELL").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("EXC-IT-06 / EXC-005 on the train with no station event for 48 h is stale; a station event clears it")
    void staleOnTrain() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(49)); // the test profile's mock feed is not polled here
        var s = of(a, "STALE");
        assertThat(s.size()).isEqualTo(1);
        assertThat(s.get(0).path("action").asText()).isEqualTo("Add station event");
        expectOk(a.post("/api/v1/bookings/" + id + "/rail/events",
                Map.of("station", "Kota", "event", "Passed", "at", clock.instant().toString())));
        assertThat(of(a, "STALE").size()).isZero();
    }

    @Test
    @DisplayName("EXC-IT-07 / EXC-007 an RR portal alert is raised with the portal's code")
    void rrAlert() {
        Api a = neha();
        gsp.alertNext(null);
        bookOnRail(a, "282000012", "26121130851");
        var r = of(a, "RR_ALERT");
        assertThat(r.size()).isEqualTo(1);
        assertThat(r.get(0).path("title").asText()).isEqualTo("RR portal alert");
        assertThat(r.get(0).path("tone").asText()).isEqualTo("r");
    }

    @Test
    @DisplayName("EXC-IT-08 / EXC-008 a blocked booking attempt is listed as Not assigned until a booking is saved")
    void notAssigned() {
        Api a = neha();
        assertThat(a.post("/api/v1/ewb/fetch", Map.of("ewbNo", "612225034410")).status()).isEqualTo(422);
        a.post("/api/v1/ewb/fetch", Map.of("ewbNo", "612225034410"));
        var n = of(a, "NOT_ASSIGNED");
        assertThat(n.size()).isEqualTo(1);
        assertThat(n.get(0).path("ewbNo").asText()).isEqualTo("612225034410");
        assertThat(n.get(0).path("bookingId").isNull()).isTrue();
        assertThat(n.get(0).path("detail").asText()).contains("27AAPCR0094M1ZR").contains("2 attempts");
        assertThat(of(ravi(), "NOT_ASSIGNED").size()).isZero();

        // the consignor re-assigns Relink on the portal; the booking goes through and the item disappears
        GspClient.EwbInfo assigned = gsp.fetch("27AAPCR0094M1ZR", shortEwb(200));
        gsp.register(new GspClient.EwbInfo("612225034410", assigned.generatedAt(), assigned.validUntil(), 644,
                "27AAPCR0094M1ZR", "Relink", assigned.consignor(), assigned.consignee(), assigned.invoiceNo(),
                assigned.invoiceDate(), assigned.invoiceValuePaise(), assigned.goods(), assigned.hsn(), assigned.packages()));
        bookEwb(a, "612225034410", null);
        assertThat(of(a, "NOT_ASSIGNED").size()).isZero();
    }

    @Test
    @DisplayName("EXC-IT-09 / EXC-013, EXC-015 take sets the owner; bulk acknowledge; other tenants cannot act")
    void takeAndBulk() {
        Api a = neha();
        for (int i = 0; i < 3; i++) bookAtTerminal(a);
        clock.advance(Duration.ofHours(49));
        var dwell = of(a, "DWELL");
        assertThat(dwell.size()).isEqualTo(3);
        assertThat(dwell.get(0).path("owner").isNull()).isTrue();
        String key = dwell.get(0).path("key").asText();
        assertThat(ravi().post("/api/v1/exceptions/take", Map.of("key", key)).status()).isEqualTo(404);
        expectOk(rahul().post("/api/v1/exceptions/take", Map.of("key", key)));
        assertThat(of(a, "DWELL").get(0).path("owner").asText()).isEqualTo("Rahul Patil");
        Api.Res r = a.post("/api/v1/exceptions/ack", Map.of("keys", dwell.findValuesAsText("key")));
        assertThat(r.at("/acknowledged").asInt()).isEqualTo(3);
        assertThat(of(a, "DWELL").size()).isZero();
        assertThat(count("select count(*) from audit_log where action='Exception taken'")).isEqualTo(1);
    }

    @Test
    @DisplayName("EXC-014 list order: EWB gap, expiring, window off, lapsed, stale, dwell, RR alert, not assigned")
    void order() {
        assertThat(ExceptionService.ORDER).containsExactly("PARTB", "EXPIRING", "WINDOW_OFF", "LAPSED", "STALE", "DWELL",
                "RR_ALERT", "NOT_ASSIGNED");
    }
}
