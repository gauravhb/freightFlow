package com.freightflow.lr;

import com.freightflow.common.Ist;
import com.freightflow.rail.RailService;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/lr.md */
class LrApiIT extends ApiIT {
    @Autowired RailService rail;

    @Test
    @DisplayName("LR-IT-01 / LR-002, LR-003 v1.0 is issued with the next number in the tenant's format")
    void issue() {
        Api a = neha();
        long id1 = book(a), id2 = book(a);
        var lr = a.get("/api/v1/bookings/" + id2 + "/lr").body();
        assertThat(lr.path("lrNo").asText()).isEqualTo("RLM/26-27/MMB/000002");
        assertThat(lr.path("versions").size()).isEqualTo(1);
        assertThat(lr.at("/versions/0/version").asText()).isEqualTo("1.0");
        assertThat(lr.at("/versions/0/content/tenant/gstin").asText()).isEqualTo("27AAPCR0094M1ZR");
        // the other tenant has its own sequence and prefix
        long acme = book(ravi());
        assertThat(ravi().get("/api/v1/bookings/" + acme + "/lr").body().path("lrNo").asText()).isEqualTo("ACM/26-27/RRL/000001");
        assertThat(id1).isNotEqualTo(id2);
    }

    @Test
    @DisplayName("LR-IT-02 / LR-004, LR-005 last mile creates v1.1; v1.0 is unchanged and superseded")
    void revisions() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        String v10Before = db.sql("select content::text from lr_version v join lr l on l.id=v.lr_id where l.booking_id=? and version='1.0'")
                .param(id).query(String.class).single();
        clock.advance(Duration.ofHours(30));
        rail.pollRunning();
        expectOk(a.post("/api/v1/bookings/" + id + "/last-mile",
                Map.of("vehicle", "RJ20GA4411", "driver", "Vinod Meena", "driverMobile", "9811122233")));
        var lr = a.get("/api/v1/bookings/" + id + "/lr").body();
        assertThat(lr.path("currentVersion").asText()).isEqualTo("1.1");
        assertThat(lr.at("/versions/0/superseded").asBoolean()).isTrue();
        assertThat(lr.at("/versions/1/superseded").asBoolean()).isFalse();
        assertThat(lr.at("/versions/0/content/lastMile/vehicle").isNull()).isTrue();
        assertThat(lr.at("/versions/1/content/lastMile/vehicle").asText()).isEqualTo("RJ 20 GA 4411");
        String v10After = db.sql("select content::text from lr_version v join lr l on l.id=v.lr_id where l.booking_id=? and version='1.0'")
                .param(id).query(String.class).single();
        assertThat(v10After).isEqualTo(v10Before);
        assertThat(lr.path("lrNo").asText()).isEqualTo("RLM/26-27/MMB/000001");
    }

    @Test
    @DisplayName("LR-IT-03 / LR-001, LR-008 PDF: one A4 page, both legs, no rail data, named after the LR")
    void pdf() throws Exception {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        Api.Res r = a.get("/api/v1/bookings/" + id + "/lr/versions/1.0/pdf");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.header("Content-Type")).isEqualTo("application/pdf");
        assertThat(r.header("Content-Disposition")).contains("RLM-26-27-MMB-000001.pdf");
        try (PDDocument doc = Loader.loadPDF(r.bytes())) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            assertThat(doc.getPage(0).getMediaBox().getWidth()).isBetween(594f, 596f); // A4
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("RLM/26-27/MMB/000001").contains("HR 55 AB 1234").contains("Leg 2")
                    .contains("To be assigned").contains("₹").contains("Powered by FreightFlow");
            assertThat(text).doesNotContain("282000012").doesNotContain("26121130851").doesNotContain("FNR");
        }
    }

    @Test
    @DisplayName("LR-008 a superseded version downloads as <LR>-vX.pdf with the SUPERSEDED stamp")
    void supersededPdf() throws Exception {
        Api a = neha();
        long id = bookArrived(a, "282000012", "26121130851");
        expectOk(a.post("/api/v1/bookings/" + id + "/last-mile",
                Map.of("vehicle", "RJ20GA4411", "driver", "Vinod Meena", "driverMobile", "9811122233")));
        Api.Res r = a.get("/api/v1/bookings/" + id + "/lr/versions/1.0/pdf");
        assertThat(r.header("Content-Disposition")).contains("RLM-26-27-MMB-000001-v1.0.pdf");
        try (PDDocument doc = Loader.loadPDF(r.bytes())) {
            assertThat(new PDFTextStripper().getText(doc)).contains("SUPERSEDED");
        }
    }

    @Test
    @DisplayName("LR-IT-04 / LR-002 concurrent bookings get distinct consecutive numbers")
    void concurrentNumbers() throws Exception {
        Api a = neha();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Long>> fs = new ArrayList<>();
        for (int i = 0; i < 20; i++) fs.add(pool.submit(() -> book(a)));
        for (Future<Long> f : fs) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();
        List<String> nos = db.sql("select lr_no from lr order by lr_no").query(String.class).list();
        assertThat(nos).hasSize(20).doesNotHaveDuplicates();
        assertThat(nos.get(0)).endsWith("000001");
        assertThat(nos.get(19)).endsWith("000020");
    }

    @Test
    @DisplayName("LR-IT-05 the LR number restarts at 000001 with the new financial year on 1 April")
    void financialYear() {
        Api a = neha();
        clock.setFixed(Ist.at(LocalDate.of(2027, 3, 31), 23, 50));
        long march = book(a);
        clock.setFixed(Ist.at(LocalDate.of(2027, 4, 1), 0, 5));
        long april = book(a);
        assertThat(a.get("/api/v1/bookings/" + march + "/lr").body().path("lrNo").asText()).isEqualTo("RLM/26-27/MMB/000001");
        assertThat(a.get("/api/v1/bookings/" + april + "/lr").body().path("lrNo").asText()).isEqualTo("RLM/27-28/MMB/000001");
    }

    @Test
    @DisplayName("LR-007 the QR points at the LR link (road legs only), not the booking link")
    void trackingLink() {
        Api a = neha();
        long id = book(a);
        String url = a.get("/api/v1/bookings/" + id + "/lr").body().at("/versions/0/content/trackingUrl").asText();
        String token = db.sql("select tracking_token from lr where booking_id=?").param(id).query(String.class).single();
        assertThat(url).isEqualTo("https://track.test/t/lr/" + token);
        var d = a.get("/api/v1/bookings/" + id).body();
        assertThat(d.path("lrUrl").asText()).isEqualTo(url);
        String bt = db.sql("select tracking_token from booking where id=?").param(id).query(String.class).single();
        assertThat(d.path("bookingUrl").asText()).isEqualTo("https://track.test/t/b/" + bt);
    }
}
