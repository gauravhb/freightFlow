package com.freightflow.rail;

import com.freightflow.common.Ist;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/rail-tracker.md RAIL-005, RAIL-012, RAIL-013. */
class RailManualApiIT extends ApiIT {

    private Map<String, Object> ev(String station, String event, java.time.Instant at) {
        return Map.of("station", station, "event", event, "at", at.toString());
    }

    @Test
    @DisplayName("RAIL-IT-09 / RAIL-013 manual station events: source Manual, out-of-order safe, arrival moves bookings")
    void manualEvents() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        long other = bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(10));
        var at = clock.instant();
        var eta = at.plus(Duration.ofHours(20));
        var r = expectOk(a.post("/api/v1/bookings/" + id + "/rail/events",
                Map.of("station", "Kota", "event", "Passed", "at", at.toString(), "eta", eta.toString()))).body();
        assertThat(r.at("/rail/rake/lastStation").asText()).isEqualTo("Kota");
        assertThat(r.at("/rail/rake/eta").asText()).isEqualTo(eta.toString());
        var kota = java.util.stream.StreamSupport.stream(r.at("/rail/events").spliterator(), false)
                .filter(e -> e.path("station").asText().equals("Kota")).findFirst().orElseThrow();
        assertThat(kota.path("source").asText()).isEqualTo("MANUAL");
        assertThat(kota.path("createdBy").asText()).isEqualTo("Neha Kulkarni");

        // an older report arriving later does not move the last station back
        expectOk(a.post("/api/v1/bookings/" + id + "/rail/events", ev("Mathura Jn", "Passed", at.minus(Duration.ofHours(3)))));
        assertThat(a.get("/api/v1/bookings/" + id).body().at("/rail/rake/lastStation").asText()).isEqualTo("Kota");

        // validation
        assertThat(a.post("/api/v1/bookings/" + id + "/rail/events", ev("Kota", "Stopped", at)).code()).isEqualTo("BAD_EVENT");
        assertThat(a.post("/api/v1/bookings/" + id + "/rail/events", ev("Kota", "Passed", at.plus(Duration.ofHours(1)))).code())
                .isEqualTo("FUTURE_TIME");
        assertThat(ravi().post("/api/v1/bookings/" + id + "/rail/events", ev("Kota", "Passed", at)).status()).isEqualTo(404);

        clock.advance(Duration.ofHours(1));
        expectOk(a.post("/api/v1/bookings/" + id + "/rail/events", ev("MLGC", "Arrived", clock.instant())));
        assertThat(a.get("/api/v1/bookings/" + id).body().at("/booking/stage").asText()).isEqualTo("arrived");
        assertThat(a.get("/api/v1/bookings/" + other).body().at("/booking/stage").asText()).isEqualTo("arrived");
        assertThat(a.post("/api/v1/bookings/" + id + "/rail/events", ev("MLGC", "Arrived", clock.instant())).code())
                .isEqualTo("RAKE_ARRIVED");
        assertThat(count("select count(*) from location_event where booking_id=? and source='RAIL' and place='Kota'", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("RAIL-IT-10 / RAIL-005 with no rail feed configured (production default) the no-feed client is used")
    void productionHasNoMockFeed() {
        new ApplicationContextRunner()
                .withUserConfiguration(NoRailStatusClient.class, MockRailStatusClient.class)
                .withBean(com.freightflow.common.AppClock.class)
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(RailStatusClient.class);
                    assertThat(ctx).hasSingleBean(NoRailStatusClient.class);
                    assertThat(ctx).doesNotHaveBean(MockRailStatusClient.class);
                });
        new ApplicationContextRunner()
                .withPropertyValues("freightflow.rail-feed=mock")
                .withUserConfiguration(NoRailStatusClient.class, MockRailStatusClient.class)
                .withBean(com.freightflow.common.AppClock.class)
                .run(ctx -> assertThat(ctx).hasSingleBean(MockRailStatusClient.class).doesNotHaveBean(NoRailStatusClient.class));
    }

    // ---------- eT-RR (RAIL-012) ----------

    private Api.Res upload(Api a, byte[] pdf) {
        return a.post("/api/v1/rail/ett-rr", Map.of("fileName", "eT-RR 282000012.pdf",
                "pdfBase64", Base64.getEncoder().encodeToString(pdf)));
    }

    @Test
    @DisplayName("RAIL-IT-07 / RAIL-012 eT-RR upload previews matched / unmatched; confirm links the matched bookings")
    void etRrUploadAndConfirm() {
        Api a = neha();
        String c1 = containerNo(), c2 = containerNo(), c3 = containerNo(), unknown = containerNo();
        long b1 = bookAtTerminal(a);
        db.sql("update booking set container_no=? where id=?").params(c1, b1).update();
        long b2 = bookEwb(a, ewbNo(), c2); // first mile: linking records gate-in first
        long acme = bookEwb(ravi(), ewbNo(), c3); // another tenant's container
        byte[] pdf = EtRrFixture.pdf("282000012", "26121130851", "DLIB", "MLGC", "16-12-2026", List.of(c1, c2, c3, unknown));

        var p = expectOk(upload(a, pdf)).body();
        assertThat(p.path("rrNo").asText()).isEqualTo("282000012");
        assertThat(p.path("fromTerminal").asText()).isEqualTo("DLIB");
        assertThat(p.path("matched").asInt()).isEqualTo(2);
        assertThat(p.path("unmatched").asInt()).isEqualTo(2);
        assertThat(p.at("/lines/2/reason").asText()).isEqualTo("No open booking"); // tenant B's container is not revealed
        assertThat(count("select count(*) from rake")).isZero(); // nothing linked yet
        assertThat(count("select count(*) from rr_upload where uploaded_by='Neha Kulkarni' and octet_length(pdf) > 0")).isEqualTo(1);
        // tenant B cannot see or confirm it
        assertThat(ravi().get("/api/v1/rail/ett-rr/" + p.path("id").asLong()).status()).isEqualTo(404);
        assertThat(ravi().post("/api/v1/rail/ett-rr/" + p.path("id").asLong() + "/confirm", Map.of()).status()).isEqualTo(404);

        var done = expectOk(a.post("/api/v1/rail/ett-rr/" + p.path("id").asLong() + "/confirm", Map.of())).body();
        assertThat(done.path("confirmed").asBoolean()).isTrue();
        assertThat(done.at("/lines/0/status").asText()).isEqualTo("LINKED");
        assertThat(count("select count(*) from rake where rr_no='282000012' and from_code='DLIB' and upload_id is not null")).isEqualTo(1);
        assertThat(count("select count(*) from booking where rake_id is not null and stage='rail' and id in (?,?)", b1, b2)).isEqualTo(2);
        assertThat(count("select count(*) from ewb_partb where mode='RAIL' and doc_no='FDLIB282000012' and status='FILED'")).isEqualTo(2);
        assertThat(count("select count(*) from booking where id=? and rake_id is null", acme)).isEqualTo(1);
        assertThat(a.post("/api/v1/rail/ett-rr/" + p.path("id").asLong() + "/confirm", Map.of()).code()).isEqualTo("ALREADY_CONFIRMED");
    }

    @Test
    @DisplayName("RAIL-IT-08 / RAIL-012 a PDF without an RR is rejected; a missing FNR must be typed on confirm")
    void etRrRejects() {
        Api a = neha();
        byte[] notRr = EtRrFixture.pdf("", null, "DLIB", "MLGC", "", List.of(containerNo()))
                ; // no RR number in the text
        assertThat(upload(a, notRr).code()).isEqualTo("NO_RR");
        assertThat(a.post("/api/v1/rail/ett-rr", Map.of("fileName", "x.pdf", "pdfBase64",
                Base64.getEncoder().encodeToString("hello".getBytes()))).code()).isEqualTo("NOT_PDF");

        String c = containerNo();
        bookEwb(a, ewbNo(), c);
        var p = expectOk(upload(a, EtRrFixture.pdf("282000012", null, "DLIB", "MLGC", "16-12-2026", List.of(c)))).body();
        assertThat(p.path("fnr").isNull()).isTrue();
        assertThat(a.post("/api/v1/rail/ett-rr/" + p.path("id").asLong() + "/confirm", Map.of()).code()).isEqualTo("INVALID_FNR");
        expectOk(a.post("/api/v1/rail/ett-rr/" + p.path("id").asLong() + "/confirm", Map.of("fnr", "26121130851")));
        assertThat(count("select count(*) from rake where fnr='26121130851'")).isEqualTo(1);
        assertThat(Ist.date(clock.instant())).isNotNull();
    }
}
