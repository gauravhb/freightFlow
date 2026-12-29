package com.freightflow.ewb;

import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/ewb.md EWB-011, EWB-012; exceptions.md EXC-007. */
class EwbRailApiIT extends ApiIT {

    @Test
    @DisplayName("EWB-IT-07 / EWB-011 the rail Part B is filed as F + station code + RR; the RR is kept as printed")
    void rrDocumentNumber() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        var rail = gsp.requests(GspClient.PartBRequest.class).stream().filter(r -> "RAIL".equals(r.mode())).toList();
        assertThat(rail).hasSize(1);
        assertThat(rail.get(0).ref()).isEqualTo("FDLIB282000012");
        var d = a.get("/api/v1/bookings/" + id).body();
        assertThat(d.at("/rail/rake/rrNo").asText()).isEqualTo("282000012");
        assertThat(d.at("/rail/docNo").asText()).isEqualTo("FDLIB282000012");
        var pb = d.at("/ewb/partB/1");
        assertThat(pb.path("ref").asText()).isEqualTo("282000012");
        assertThat(pb.path("docNo").asText()).isEqualTo("FDLIB282000012");
        assertThat(count("select count(*) from gsp_call where operation='PARTB' and request->>'ref' = 'FDLIB282000012'")).isEqualTo(1);
    }

    @Test
    @DisplayName("EWB-IT-08 / EWB-012, EXC-007 an RR portal alert is stored and raised; a corrected RR clears it")
    void rrAlert() {
        Api a = neha();
        gsp.alertNext(null);
        long id = bookOnRail(a, "282000012", "26121130851");
        var pb = a.get("/api/v1/bookings/" + id).body().at("/ewb/partB/1");
        assertThat(pb.path("portalAlertCode").asText()).isEqualTo("823");
        var exc = a.get("/api/v1/exceptions?type=RR_ALERT").body();
        assertThat(exc.size()).isEqualTo(1);
        assertThat(exc.get(0).path("detail").asText()).startsWith("Portal 823:");
        assertThat(exc.get(0).path("action").asText()).isEqualTo("Correct RR");
        assertThat(count("select count(*) from gsp_call where operation='RRALERT'")).isEqualTo(1);

        expectOk(a.put("/api/v1/bookings/" + id + "/rail", Map.of("rrNo", "282000013", "fnr", "26121130852")));
        assertThat(a.get("/api/v1/exceptions?type=RR_ALERT").body().size()).isZero();
        assertThat(ravi().get("/api/v1/bookings/" + id).status()).isEqualTo(404);
    }
}
