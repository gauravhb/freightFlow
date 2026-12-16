package com.freightflow.ewb;

import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/ewb.md */
class EwbApiIT extends ApiIT {
    @Autowired EwbService ewbs;

    @Test
    @DisplayName("EWB-IT-01 / EWB-001 fetch validates the number and reports unknown EWBs")
    void fetchValidation() {
        Api a = neha();
        assertThat(a.post("/api/v1/ewb/fetch", Map.of("ewbNo", "12345")).code()).isEqualTo("BAD_EWB_NO");
        assertThat(a.post("/api/v1/ewb/fetch", Map.of("ewbNo", "000012345678")).code()).isEqualTo("EWB_NOT_FOUND");
        gsp.failNext(MockGspClient.Op.FETCH, MockGspClient.Failure.TRANSIENT, 1);
        assertThat(a.post("/api/v1/ewb/fetch", Map.of("ewbNo", "612225031188")).status()).isEqualTo(503);
        assertThat(a.post("/api/v1/ewb/fetch", Map.of("ewbNo", "612225031188")).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("EWB-IT-02 / EWB-005 same conveyance is filed once; every GSP call is logged (EWB-008)")
    void coalesce() {
        Api a = neha();
        long id = book(a);
        int calls = gsp.calls(MockGspClient.Op.PARTB);
        var b = db.sql("select * from booking where id=?").param(id).query(com.freightflow.booking.Booking::map).single();
        ewbs.file(b, "road1", b.fmVehicle(), "x", "test");
        assertThat(gsp.calls(MockGspClient.Op.PARTB)).isEqualTo(calls);
        assertThat(count("select count(*) from ewb_partb")).isEqualTo(1);
        assertThat(count("select count(*) from gsp_call where operation='PARTB' and ok")).isEqualTo(1);
        assertThat(count("select count(*) from gsp_call where operation='FETCH'")).isEqualTo(1);
    }

    @Test
    @DisplayName("EWB-IT-03 / EWB-006 transient failures retry with backoff and file once")
    void transientRetry() {
        Api a = neha();
        long id = bookAtTerminal(a);
        gsp.failNext(MockGspClient.Op.PARTB, MockGspClient.Failure.TRANSIENT, 2);
        a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851"));
        assertThat(partb(id, "rail")).isEqualTo("PENDING");
        assertThat(ewbs.retryDue()).isZero(); // not due yet
        clock.advance(Duration.ofMinutes(1));
        ewbs.retryDue();
        assertThat(partb(id, "rail")).isEqualTo("PENDING");
        clock.advance(Duration.ofMinutes(5));
        ewbs.retryDue();
        assertThat(partb(id, "rail")).isEqualTo("FILED");
        assertThat(count("select count(*) from gsp_call where operation='PARTB' and ewb_no=(select ewb_no from booking where id=?)", id)).isEqualTo(4);
    }

    private String partb(long id, String leg) {
        return db.sql("select p.status from ewb_partb p join ewb e on e.id=p.ewb_id where e.booking_id=? and p.leg=?")
                .params(id, leg).query(String.class).single();
    }

    @Test
    @DisplayName("EWB-IT-04 / EWB-007 a rejection is not retried, raises Part B not updated, and File Part B clears it")
    void rejection() {
        Api a = neha();
        long id = bookAtTerminal(a);
        gsp.failNext(MockGspClient.Op.PARTB, MockGspClient.Failure.REJECT, 1);
        a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851"));
        assertThat(partb(id, "rail")).isEqualTo("FAILED");
        clock.advance(Duration.ofHours(1));
        assertThat(ewbs.retryDue()).isZero();
        var exc = a.get("/api/v1/exceptions").body();
        assertThat(exc.size()).isEqualTo(1);
        assertThat(exc.get(0).path("type").asText()).isEqualTo("PARTB");
        assertThat(exc.get(0).path("detail").asText()).contains("EWB shows Road · HR 55 AB 1234").contains("Rail · 282000012");

        Api.Res fix = a.post("/api/v1/bookings/" + id + "/ewb/partb", Map.of());
        assertThat(fix.status()).isEqualTo(200);
        assertThat(partb(id, "rail")).isEqualTo("FILED");
        assertThat(a.get("/api/v1/exceptions").body().size()).isZero();
    }

    @Test
    @DisplayName("EWB-007 File Part B shows the portal message when it fails again")
    void fileAgainFails() {
        Api a = neha();
        long id = bookAtTerminal(a);
        gsp.failNext(MockGspClient.Op.PARTB, MockGspClient.Failure.REJECT, 2);
        a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000012", "fnr", "26121130851"));
        Api.Res r = a.post("/api/v1/bookings/" + id + "/ewb/partb", Map.of());
        assertThat(r.status()).isEqualTo(502);
        assertThat(r.body().path("detail").asText()).contains("Portal rejected");
    }

    @Test
    @DisplayName("EWB-IT-05 / EWB-003 Part B must follow road → rail → road")
    void order() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        var b = db.sql("select * from booking where id=?").param(id).query(com.freightflow.booking.Booking::map).single();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ewbs.file(b, "road1", "MH 01 ZZ 0001", "x", "test"))
                .hasMessageContaining("road → rail → road");
    }

    @Test
    @DisplayName("EWB-009 EWB tab data: Part B history and validity")
    void detail() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        var d = a.get("/api/v1/bookings/" + id).body();
        var pb = d.at("/ewb/partB");
        assertThat(pb.size()).isEqualTo(2);
        assertThat(pb.get(0).path("mode").asText()).isEqualTo("ROAD");
        assertThat(pb.get(1).path("mode").asText()).isEqualTo("RAIL");
        assertThat(pb.get(1).path("ref").asText()).isEqualTo("282000012");
        assertThat(d.at("/ewb/ewb/expiresAt").asText()).isNotBlank();
    }

    @Test
    @DisplayName("EWB-IT-06 / EWB-010 GSP credentials are stored encrypted and never returned")
    void credentialsSecret() {
        Api a = neha();
        assertThat(a.put("/api/v1/settings/gsp-credentials", Map.of("username", "relink_api", "password", "S3cret-Pa55")).status()).isEqualTo(200);
        String stored = db.sql("select gsp_credentials_enc from tenant_settings where tenant_id=(select id from tenant where code='relink')")
                .query(String.class).single();
        assertThat(stored).doesNotContain("S3cret").doesNotContain("relink_api");
        String settings = a.get("/api/v1/settings").body().toString();
        assertThat(settings).doesNotContain("S3cret").contains("\"gspCredentialsSupplied\":true");
        assertThat(count("select count(*) from audit_log where detail like '%S3cret%' or result like '%S3cret%'")).isZero();
        assertThat(count("select count(*) from gsp_call where request::text like '%S3cret%'")).isZero();
    }
}
