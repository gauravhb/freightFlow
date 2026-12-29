package com.freightflow.exception;

import com.freightflow.ewb.MockGspClient;
import com.freightflow.rail.RailService;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/exceptions.md (Part B and extension failures are also covered in EwbApiIT / ExtensionApiIT). */
class ExceptionApiIT extends ApiIT {
    @Autowired RailService rail;

    @Test
    @DisplayName("EXC-IT-01 / EXC-001, EXC-004 Part B lag raises an exception that disappears when filed")
    void partB() {
        Api a = neha();
        long id = bookAtTerminal(a);
        gsp.failNext(MockGspClient.Op.PARTB, MockGspClient.Failure.REJECT, 1);
        a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851"));
        var e = a.get("/api/v1/exceptions").body().get(0);
        assertThat(e.path("title").asText()).isEqualTo("EWB gap");
        assertThat(e.path("type").asText()).isEqualTo("PARTB");
        assertThat(e.path("tone").asText()).isEqualTo("r");
        assertThat(e.path("containerNo").asText()).isNotBlank();
        assertThat(e.path("since").asText()).isNotBlank();
        expectOk(a.post("/api/v1/bookings/" + id + "/ewb/partb", Map.of()));
        assertThat(a.get("/api/v1/exceptions").body().size()).isZero();
    }

    @Test
    @DisplayName("EXC-IT-02 / EXC-006, EXC-011 dwell over free time: acknowledge hides it; a new terminal stay raises it again")
    void dwell() {
        Api a = neha();
        long id = bookAtTerminal(a);
        clock.advance(Duration.ofHours(49));
        var list = a.get("/api/v1/exceptions?type=DWELL").body();
        assertThat(list.size()).isEqualTo(1);
        assertThat(list.get(0).path("type").asText()).isEqualTo("DWELL");
        assertThat(list.get(0).path("detail").asText()).isEqualTo("49h at DLIB · free time 48h");
        String key = list.get(0).path("key").asText();
        expectOk(a.post("/api/v1/exceptions/ack", Map.of("keys", List.of(key))));
        assertThat(a.get("/api/v1/exceptions?type=DWELL").body().size()).isZero();

        expectOk(a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851")));
        clock.advance(Duration.ofHours(30));
        rail.pollRunning(); // arrives at MLGC
        clock.advance(Duration.ofHours(50));
        var again = a.get("/api/v1/exceptions?type=DWELL").body();
        assertThat(again.size()).isEqualTo(1);
        assertThat(again.get(0).path("detail").asText()).contains("at MLGC");
    }

    @Test
    @DisplayName("EXC-011, EXC-015 only acknowledgeable items can be acknowledged, in bulk; other tenants' keys are 404")
    void ackRules() {
        Api a = neha();
        long b1 = bookAtTerminal(a), b2 = bookAtTerminal(a);
        book(a); // stays on the first-mile truck: stale after 48 h
        clock.advance(Duration.ofHours(60));
        List<String> keys = a.get("/api/v1/exceptions?type=DWELL").body().findValuesAsText("key");
        assertThat(keys).hasSize(2);
        String stale = a.get("/api/v1/exceptions?type=STALE").body().get(0).path("key").asText();
        assertThat(a.post("/api/v1/exceptions/ack", Map.of("keys", List.of(stale))).code()).isEqualTo("NOT_ACKNOWLEDGEABLE");
        assertThat(a.post("/api/v1/exceptions/ack", Map.of("keys", List.of("partb|" + b1 + "|X"))).status()).isEqualTo(404);
        assertThat(ravi().post("/api/v1/exceptions/ack", Map.of("keys", keys)).status()).isEqualTo(404);
        Api.Res r = a.post("/api/v1/exceptions/ack", Map.of("keys", keys));
        assertThat(r.at("/acknowledged").asInt()).isEqualTo(2);
        assertThat(r.at("/exceptions").findValuesAsText("type")).doesNotContain("DWELL");
        assertThat(b2).isNotEqualTo(b1);
    }

    @Test
    @DisplayName("EXC-IT-03 / EXC-016 delivered bookings produce no exceptions; EXC-014 order by type then age")
    void deliveredAndOrder() {
        Api a = neha();
        long dwell = bookAtTerminal(a);
        clock.advance(Duration.ofHours(50));
        long lag = bookAtTerminal(a);
        gsp.failNext(MockGspClient.Op.PARTB, MockGspClient.Failure.REJECT, 1);
        a.put("/api/v1/bookings/" + lag + "/rail", Map.of("rrNo", "282000055", "fnr", "26121130855"));
        var list = a.get("/api/v1/exceptions").body();
        assertThat(list.findValuesAsText("type")).containsExactly("PARTB", "DWELL");
        db.sql("update booking set stage='delivered' where id in (?,?)").params(dwell, lag).update();
        assertThat(a.get("/api/v1/exceptions").body().size()).isZero();
    }
}
