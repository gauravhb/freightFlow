package com.freightflow.booking;

import com.freightflow.rail.RailService;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/booking.md */
class BookingApiIT extends ApiIT {
    @Autowired RailService rail;

    @Test
    @DisplayName("BKG-IT-01 / BKG-005 creating a booking issues LR v1.0, files first-mile Part B and audits it")
    void create() {
        Api a = neha();
        String ewb = ewbNo(), cont = containerNo();
        Api.Res r = a.post("/api/v1/bookings", bookingBody(ewb, cont));
        assertThat(r.status()).isEqualTo(201);
        long id = r.at("/booking/id").asLong();
        assertThat(r.at("/booking/bookingNo").asText()).isEqualTo("BKG-161226-0001");
        assertThat(r.at("/booking/stage").asText()).isEqualTo("road1");
        assertThat(r.at("/booking/fmVehicle").asText()).isEqualTo("HR 55 AB 1234");
        assertThat(r.at("/lr/lrNo").asText()).isEqualTo("RLM/26-27/MMB/000001");
        assertThat(r.at("/lr/currentVersion").asText()).isEqualTo("1.0");

        assertThat(count("select count(*) from booking where id=? and container_no=? and ewb_no=?", id, cont, ewb)).isEqualTo(1);
        assertThat(count("select count(*) from lr_version v join lr l on l.id=v.lr_id where l.booking_id=? and v.version='1.0'", id)).isEqualTo(1);
        assertThat(count("select count(*) from ewb_partb p join ewb e on e.id=p.ewb_id where e.booking_id=? and p.leg='road1' and p.status='FILED' and p.ref='HR 55 AB 1234'", id)).isEqualTo(1);
        assertThat(count("select count(*) from audit_log where booking_id=? and action like 'Booking created%'", id)).isEqualTo(1);
        assertThat(count("select count(*) from location_event where booking_id=?", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("BKG-IT-02 / BKG-002 an EWB naming another transporter blocks the booking; only the attempt is recorded")
    void notTransporter() {
        Api a = neha();
        Api.Res fetch = a.post("/api/v1/ewb/fetch", Map.of("ewbNo", "6122 2503 4410"));
        assertThat(fetch.status()).isEqualTo(422);
        assertThat(fetch.code()).isEqualTo("NOT_TRANSPORTER");
        assertThat(fetch.body().path("detail").asText()).contains("27AAPCR0094M1ZR").contains("Relink is not the assigned transporter");

        Api.Res r = a.post("/api/v1/bookings", bookingBody("612225034410", containerNo()));
        assertThat(r.status()).isEqualTo(422);
        assertThat(count("select count(*) from booking")).isZero();
        assertThat(count("select count(*) from number_sequence")).isZero();
        assertThat(count("select attempts from booking_block where ewb_no = '612225034410'")).isEqualTo(2);
    }

    @Test
    @DisplayName("BKG-003 a successful fetch returns parties, invoice and validity from the EWB")
    void fetch() {
        Api.Res r = neha().post("/api/v1/ewb/fetch", Map.of("ewbNo", "612225031188"));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.at("/consignor/name").asText()).isNotBlank();
        assertThat(r.at("/invoiceNo").asText()).startsWith("INV/");
        assertThat(r.at("/transporterGstin").asText()).isEqualTo("27AAPCR0094M1ZR");
    }

    @Test
    @DisplayName("BKG-IT-03 / BKG-006 Booking No. runs per day and restarts the next IST day")
    void numbering() {
        Api a = neha();
        long b1 = book(a), b2 = book(a);
        clock.setFixed(T0.plus(Duration.ofHours(7))); // 00:40 IST next day
        long b3 = book(a);
        assertThat(no(b1)).isEqualTo("BKG-161226-0001");
        assertThat(no(b2)).isEqualTo("BKG-161226-0002");
        assertThat(no(b3)).isEqualTo("BKG-171226-0001");
    }

    private String no(long id) {
        return db.sql("select booking_no from booking where id=?").param(id).query(String.class).single();
    }

    @Test
    @DisplayName("BKG-IT-04 / BKG-004 invalid container, duplicate EWB and duplicate open container are rejected")
    void validation() {
        Api a = neha();
        var bad = bookingBody(ewbNo(), "TGHU1234560");
        if (ContainerNo.valid("TGHU1234560")) bad.put("containerNo", "TGHU1234561");
        assertThat(a.post("/api/v1/bookings", bad).code()).isEqualTo("BAD_CONTAINER");

        String ewb = ewbNo(), cont = containerNo();
        assertThat(a.post("/api/v1/bookings", bookingBody(ewb, cont)).status()).isEqualTo(201);
        assertThat(a.post("/api/v1/bookings", bookingBody(ewb, containerNo())).code()).isEqualTo("EWB_IN_USE");
        assertThat(a.post("/api/v1/bookings", bookingBody(ewbNo(), cont)).code()).isEqualTo("CONTAINER_IN_USE");

        var same = bookingBody(ewbNo(), containerNo());
        same.put("destTerminal", "DLIB");
        assertThat(a.post("/api/v1/bookings", same).code()).isEqualTo("SAME_TERMINAL");
        var mob = bookingBody(ewbNo(), containerNo());
        mob.put("driverMobile", "12345");
        assertThat(a.post("/api/v1/bookings", mob).code()).isEqualTo("BAD_MOBILE");
        assertThat(count("select count(*) from booking")).isEqualTo(1);
    }

    @Test
    @DisplayName("BKG-IT-05 / BKG-007..BKG-010 full lifecycle through the API")
    void lifecycle() {
        Api a = neha();
        long id = book(a);
        assertThat(stage(a, id)).isEqualTo("road1");
        expectOk(a.post("/api/v1/bookings/" + id + "/gate-in", Map.of()));
        assertThat(stage(a, id)).isEqualTo("terminal");
        expectOk(a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851")));
        assertThat(stage(a, id)).isEqualTo("rail");

        clock.advance(Duration.ofHours(30)); // past the mock rake's arrival
        rail.pollRunning();
        assertThat(stage(a, id)).isEqualTo("arrived");

        Api.Res lm = a.post("/api/v1/bookings/" + id + "/last-mile",
                Map.of("vehicle", "RJ 20 GA 4411", "driver", "Vinod Meena", "driverMobile", "9811122233"));
        assertThat(lm.status()).isEqualTo(200);
        assertThat(lm.at("/booking/stage").asText()).isEqualTo("road2");
        assertThat(lm.at("/lr/currentVersion").asText()).isEqualTo("1.1");

        Api.Res pod = a.post("/api/v1/bookings/" + id + "/pod", Map.of("receivedBy", "S. Gupta", "note", "OK"));
        assertThat(pod.at("/booking/stage").asText()).isEqualTo("delivered");
        assertThat(count("select count(*) from ewb where booking_id=? and status='CLOSED'", id)).isEqualTo(1);
        assertThat(pod.at("/exceptions").size()).isZero();

        // BKG-007: never backwards
        assertThat(a.post("/api/v1/bookings/" + id + "/gate-in", Map.of()).code()).isEqualTo("STAGE_ORDER");
    }

    private String stage(Api a, long id) { return a.get("/api/v1/bookings/" + id).at("/booking/stage").asText(); }

    @Test
    @DisplayName("BKG-008 last mile cannot be recorded before the rake arrives")
    void lastMileOrder() {
        Api a = neha();
        long id = bookAtTerminal(a);
        Api.Res r = a.post("/api/v1/bookings/" + id + "/last-mile",
                Map.of("vehicle", "RJ 20 GA 4411", "driver", "Vinod Meena", "driverMobile", "9811122233"));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("STAGE_ORDER");
    }

    @Test
    @DisplayName("BKG-011 / BKG-012 list shows the key numbers and search finds by container, LR, RR and truck")
    void listAndSearch() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        book(a);
        var row = a.get("/api/v1/bookings").body().get(0);
        assertThat(a.get("/api/v1/bookings").body().size()).isEqualTo(2);
        String cont = db.sql("select container_no from booking where id=?").param(id).query(String.class).single();
        String lr = db.sql("select lr_no from lr where booking_id=?").param(id).query(String.class).single();
        for (String q : new String[]{cont, lr, "282000012", "26121130851", "HR 55"}) {
            var res = a.get("/api/v1/bookings?q=" + java.net.URLEncoder.encode(q, java.nio.charset.StandardCharsets.UTF_8)).body();
            assertThat(res.findValuesAsText("id")).as("search " + q).contains(String.valueOf(id));
        }
        var found = a.get("/api/v1/bookings?q=282000012").body();
        assertThat(found.size()).isEqualTo(1);
        assertThat(found.get(0).path("rrNo").asText()).isEqualTo("282000012");
        assertThat(found.get(0).path("lrNo").asText()).isEqualTo(lr);
        assertThat(row.has("ewbExpiresAt")).isTrue();
    }

    @Test
    @DisplayName("BKG-IT-06 tenant B cannot list, open or change tenant A's bookings")
    void tenantIsolation() {
        long id = book(neha());
        Api r = ravi();
        assertThat(r.get("/api/v1/bookings").body().size()).isZero();
        assertThat(r.get("/api/v1/bookings/" + id).status()).isEqualTo(404);
        assertThat(r.post("/api/v1/bookings/" + id + "/gate-in", Map.of()).status()).isEqualTo(404);
        assertThat(r.get("/api/v1/bookings/" + id + "/lr/versions/1.0/pdf").status()).isEqualTo(404);
        assertThat(stage(neha(), id)).isEqualTo("road1");
    }
}
