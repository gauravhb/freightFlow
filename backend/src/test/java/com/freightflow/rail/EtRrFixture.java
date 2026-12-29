package com.freightflow.rail;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Builds an eT-RR-like PDF for tests (our own layout; the real sample eT-RR is not yet available). */
public final class EtRrFixture {
    private EtRrFixture() {}

    public static byte[] pdf(String rr, String fnr, String from, String to, String date, List<String> containers) {
        StringBuilder rows = new StringBuilder();
        int i = 1;
        for (String c : containers)
            rows.append("<tr><td>").append(i++).append("</td><td>").append(c).append("</td><td>40</td><td>BLCU</td></tr>");
        String html = "<html><body style='font-family:sans-serif;font-size:11px'>"
                + "<h3>INDIAN RAILWAYS - ELECTRONIC TRANSMITTED RAILWAY RECEIPT (eT-RR)</h3>"
                + "<p>RR No: " + rr + "</p><p>RR Date: " + date + "</p>"
                + (fnr == null ? "" : "<p>FNR No: " + fnr + "</p>")
                + "<p>From Station: " + from + "</p><p>To Station: " + to + "</p>"
                + "<p>Commodity: CONTAINERS (LOADED)</p>"
                + "<table><tr><th>Sl</th><th>Container No</th><th>Size</th><th>Type</th></tr>" + rows + "</table>"
                + "</body></html>";
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder b = new PdfRendererBuilder();
            b.withHtmlContent(html, null);
            b.toStream(out);
            b.run();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

}
