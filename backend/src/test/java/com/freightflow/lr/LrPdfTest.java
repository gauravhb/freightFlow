package com.freightflow.lr;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** LR-006, LR-008 layout checks without a database. */
class LrPdfTest {
    static Map<String, Object> sample(boolean lastMile) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("lrNo", "RLM/26-27/MMB/000372");
        c.put("version", lastMile ? "1.1" : "1.0");
        c.put("date", "16 Dec 2026");
        c.put("tenant", Map.of("name", "Relink Logistics and Multimodal Pvt Ltd", "gstin", "27AAPCR0094M1ZR",
                "address", "Office 12, Sector 19D, Vashi, Navi Mumbai, MH 400703", "phone", "+91 22 4000 1200",
                "email", "ops@relinklogistics.in"));
        c.put("consignor", Map.of("name", "ASR Cotton", "gstin", "24AAKFA5512J1Z3", "city", "Godavari, GJ"));
        c.put("consignee", Map.of("name", "Vardhman Spinning", "gstin", "03AABCV2211K1Z9", "city", "Ludhiana, PB"));
        Map<String, Object> fm = new LinkedHashMap<>(Map.of("from", "Godavari, GJ", "to", "ICD Khodiyar", "vehicle", "GJ 01 AB 1234",
                "driver", "Rajesh Patel", "mobile", "9876543210"));
        Map<String, Object> lm = new LinkedHashMap<>();
        lm.put("from", "ICD Ludhiana"); lm.put("to", "Ludhiana, PB");
        lm.put("vehicle", lastMile ? "PB 10 CD 5678" : null);
        lm.put("driver", lastMile ? "Harpreet Singh" : null);
        lm.put("mobile", lastMile ? "9812345678" : null);
        c.put("firstMile", fm);
        c.put("lastMile", lm);
        c.put("ewb", Map.of("no", "612225030971", "validUntil", "02 Dec 2026, 23:59"));
        c.put("container", Map.of("no", "TGHU1234567", "size", "40", "seal", "RL4455667", "weightKg", 18500));
        c.put("invoice", Map.of("no", "INV/26-27/4521", "value", "₹24,50,000"));
        c.put("goods", "Cotton bales");
        c.put("packages", 96);
        c.put("paymentMode", "TO PAY");
        c.put("freight", Map.of("road", "₹13,500", "leg1", "₹6,700", "leg2", "₹6,800"));
        c.put("terms", "Goods are carried at owner's risk unless insured. Subject to Mumbai jurisdiction. Claims must be notified within 7 days of delivery.");
        c.put("trackingUrl", "https://freightflow.example/t/t_I0cIsPHRMGhAjpkZQqay5r");
        return c;
    }

    static byte[] render(boolean superseded, boolean lastMile) {
        return new LrPdf().render(new LrService.Version(lastMile ? "1.1" : "1.0", Instant.now(), "Neha", "Issued",
                superseded, sample(lastMile)));
    }

    @Test
    @DisplayName("LR-008 one A4 page; LR number on one line; SUPERSEDED stamp on old versions")
    void layout() throws Exception {
        byte[] pdf = render(true, false);
        if (System.getenv("LR_PDF_OUT") != null) java.nio.file.Files.write(java.nio.file.Path.of(System.getenv("LR_PDF_OUT")), pdf);
        try (PDDocument d = Loader.loadPDF(pdf)) {
            assertThat(d.getNumberOfPages()).isEqualTo(1);
            String t = new PDFTextStripper().getText(d);
            assertThat(t).contains("RLM/26-27/MMB/000372").contains("SUPERSEDED").contains("₹13,500").contains("→");
        }
        try (PDDocument d = Loader.loadPDF(render(false, true))) {
            String t = new PDFTextStripper().getText(d);
            assertThat(t).doesNotContain("SUPERSEDED").contains("PB 10 CD 5678");
        }
    }
}
