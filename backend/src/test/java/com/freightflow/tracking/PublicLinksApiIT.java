package com.freightflow.tracking;

import com.freightflow.rail.RailService;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/public-tracking.md TRK-001, TRK-009, TRK-010; lr.md LR-007. */
class PublicLinksApiIT extends ApiIT {
    @Autowired RailService rail;

    @Test
    @DisplayName("TRK-IT-03 / TRK-010 the LR link shows road legs only: no rail, trucks, GSTINs or amounts")
    void lrPageIsRoadOnly() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(17));
        rail.pollRunning();
        String lrToken = db.sql("select tracking_token from lr where booking_id=?").param(id).query(String.class).single();
        String bToken = db.sql("select tracking_token from booking where id=?").param(id).query(String.class).single();

        Api.Res r = anon().get("/api/v1/public/track/lr/" + lrToken);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.at("/lrNo").asText()).isEqualTo("RLM/26-27/MMB/000001");
        assertThat(r.at("/legs/0/name").asText()).isEqualTo("First mile");
        assertThat(r.at("/legs/0/status").asText()).isEqualTo("At terminal");
        assertThat(r.at("/legs/1/status").asText()).isEqualTo("Not started");
        String json = r.body().toString();
        assertThat(json).doesNotContain("282000012").doesNotContain("26121130851").doesNotContain("FNR")
                .doesNotContain("Palwal").doesNotContain("Mathura").doesNotContain("Gangapur").doesNotContain("train")
                .doesNotContain("HR 55 AB 1234").doesNotContain("Ramesh").doesNotContain("9876543210").doesNotContain("₹")
                .doesNotContainPattern("\\d{2}[A-Z]{5}\\d{4}[A-Z]\\d[A-Z][0-9A-Z]");

        // TRK-009: the booking link shows the rail journey
        Api.Res b = anon().get("/api/v1/public/track/" + bToken);
        assertThat(b.at("/headline").asText()).isEqualTo("On the train");
        // tokens are not interchangeable
        assertThat(anon().get("/api/v1/public/track/" + lrToken).status()).isEqualTo(404);
        assertThat(anon().get("/api/v1/public/track/lr/" + bToken).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("TRK-010 after delivery the LR page shows both road legs done")
    void lrPageDelivered() {
        Api a = neha();
        long id = bookArrived(a, "282000012", "26121130851");
        expectOk(a.post("/api/v1/bookings/" + id + "/last-mile",
                Map.of("vehicle", "RJ20GA4411", "driver", "Vinod Meena", "driverMobile", "9811122233")));
        expectOk(a.post("/api/v1/bookings/" + id + "/pod", Map.of("receivedBy", "Store manager")));
        String lrToken = db.sql("select tracking_token from lr where booking_id=?").param(id).query(String.class).single();
        Api.Res r = anon().get("/api/v1/public/track/lr/" + lrToken);
        assertThat(r.at("/version").asText()).isEqualTo("1.1");
        assertThat(r.at("/legs/1/status").asText()).isEqualTo("Delivered");
        assertThat(r.body().toString()).doesNotContain("RJ 20 GA 4411").doesNotContain("Vinod");
        assertThat(r.at("/updates/0/text").asText()).isEqualTo("Delivered");
    }
}
