package com.freightflow.rail;

import com.freightflow.ewb.MockGspClient;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/rail-tracker.md */
class RailApiIT extends ApiIT {
    @Autowired RailService rail;

    @Test
    @DisplayName("RAIL-IT-01 / RAIL-001, RAIL-004 linking at the terminal puts the container on rail and files rail Part B once")
    void link() {
        Api a = neha();
        long id = bookAtTerminal(a);
        int calls = gsp.calls(MockGspClient.Op.PARTB);
        Api.Res r = a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282 000 012", "fnr", "26121130851"));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.at("/booking/stage").asText()).isEqualTo("rail");
        assertThat(r.at("/rail/rake/rrNo").asText()).isEqualTo("282000012");
        assertThat(r.at("/rail/rake/fnr").asText()).isEqualTo("26121130851");
        assertThat(count("select count(*) from rake")).isEqualTo(1);
        assertThat(gsp.calls(MockGspClient.Op.PARTB)).isEqualTo(calls + 1);
        assertThat(count("select count(*) from ewb_partb where leg='rail' and status='FILED' and ref='282000012'")).isEqualTo(1);
    }

    @Test
    @DisplayName("RAIL-004 linking from First mile records gate-in first")
    void linkFromFirstMile() {
        Api a = neha();
        long id = book(a);
        Api.Res r = a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851"));
        assertThat(r.at("/booking/stage").asText()).isEqualTo("rail");
        assertThat(r.at("/booking/gateInAt").isNull()).isFalse();
    }

    @Test
    @DisplayName("RAIL-IT-02 / RAIL-003 a second container on the same RR joins the same rake")
    void sharedRake() {
        Api a = neha();
        long b1 = bookOnRail(a, "282000012", "26121130851");
        long b2 = bookOnRail(a, "282000012", "26121130851");
        assertThat(count("select count(*) from rake")).isEqualTo(1);
        assertThat(count("select count(distinct rake_id) from booking where id in (?,?)", b1, b2)).isEqualTo(1);
        long b3 = bookAtTerminal(a);
        assertThat(a.put("/api/v1/bookings/" + b3 + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130852")).code())
                .isEqualTo("RR_FNR_MISMATCH");
    }

    @Test
    @DisplayName("RAIL-IT-03 / RAIL-002 RR must be 9 digits and FNR 11 digits")
    void validation() {
        Api a = neha();
        long id = bookAtTerminal(a);
        assertThat(a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "28200001", "fnr", "26121130851")).code()).isEqualTo("INVALID_RR");
        assertThat(a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "2612113085")).code()).isEqualTo("INVALID_FNR");
        assertThat(count("select count(*) from rake")).isZero();
    }

    @Test
    @DisplayName("RAIL-IT-04 / RAIL-006 out-of-order events: last station is the latest by event time")
    void outOfOrder() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(17)); // departed + a couple of stations passed
        rail.pollRunning(); // the mock returns events newest-first
        var rk = a.get("/api/v1/bookings/" + id).body().at("/rail/rake");
        var events = a.get("/api/v1/bookings/" + id).body().at("/rail/events");
        assertThat(events.size()).isGreaterThanOrEqualTo(3);
        String latestStation = events.get(events.size() - 1).path("station").asText();
        assertThat(rk.path("lastStation").asText()).isEqualTo(latestStation);
        assertThat(rk.path("status").asText()).isEqualTo("RUNNING");
        // polling again stores nothing new and keeps the same last station
        int n = count("select count(*) from rake_event");
        rail.pollRunning();
        assertThat(count("select count(*) from rake_event")).isEqualTo(n);
    }

    @Test
    @DisplayName("RAIL-IT-05 / RAIL-007 rake arrival moves every linked container to the destination terminal")
    void arrival() {
        Api a = neha();
        long b1 = bookOnRail(a, "282000012", "26121130851");
        long b2 = bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(30));
        rail.pollRunning();
        assertThat(count("select count(*) from booking where id in (?,?) and stage='arrived' and arrived_at is not null", b1, b2)).isEqualTo(2);
        assertThat(count("select count(*) from rake where status='ARRIVED'")).isEqualTo(1);
        assertThat(count("select count(*) from location_event where booking_id=? and source='TERMINAL' and place='MLGC'", b1)).isEqualTo(1);
    }

    @Test
    @DisplayName("RAIL-IT-06 / RAIL-008, RAIL-009 tracker filters and search")
    void tracker() {
        Api a = neha();
        long running = bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(1));
        long early = bookOnRail(a, "282000099", "26121130899");
        // make the first rake arrive but not the second
        db.sql("update rake set created_at = created_at - interval '40 hours' where rr_no='282000099'").update();
        rail.pollRunning();
        var all = a.get("/api/v1/rail/tracker").body();
        assertThat(all.size()).isEqualTo(2);
        var run = a.get("/api/v1/rail/tracker?status=running").body();
        assertThat(run.size()).isEqualTo(1);
        assertThat(run.get(0).path("bookingId").asLong()).isEqualTo(running);
        assertThat(run.get(0).path("eta").isNull()).isFalse();
        var arr = a.get("/api/v1/rail/tracker?status=arrived").body();
        assertThat(arr.size()).isEqualTo(1);
        assertThat(arr.get(0).path("bookingId").asLong()).isEqualTo(early);
        assertThat(arr.get(0).path("eta").isNull()).isTrue(); // shown as "—"
        assertThat(a.get("/api/v1/rail/tracker?q=26121130851").body().size()).isEqualTo(1);
        assertThat(a.get("/api/v1/rail/tracker?q=nothing").body().size()).isZero();
        assertThat(ravi().get("/api/v1/rail/tracker").body().size()).isZero();
    }

    @Test
    @DisplayName("RAIL-011 RR/FNR can be corrected before arrival; Part B is refiled with the new RR")
    void correction() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        Api.Res r = a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000013", "fnr", "26121130853"));
        assertThat(r.at("/rail/rake/rrNo").asText()).isEqualTo("282000013");
        assertThat(count("select count(*) from ewb_partb where leg='rail' and status='FILED'")).isEqualTo(2);
        assertThat(a.get("/api/v1/exceptions").body().size()).isZero();
    }
}
