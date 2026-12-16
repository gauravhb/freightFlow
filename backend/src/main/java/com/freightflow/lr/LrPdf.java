package com.freightflow.lr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Map;

/** LR-008/LR-010: renders one A4 page from a stored LR version. */
@Component
public class LrPdf {

    @SuppressWarnings("unchecked")
    public byte[] render(LrService.Version v) {
        Map<String, Object> c = v.content();
        Map<String, Object> t = (Map<String, Object>) c.get("tenant");
        Map<String, Object> cr = (Map<String, Object>) c.get("consignor");
        Map<String, Object> ce = (Map<String, Object>) c.get("consignee");
        Map<String, Object> fm = (Map<String, Object>) c.get("firstMile");
        Map<String, Object> lm = (Map<String, Object>) c.get("lastMile");
        Map<String, Object> ewb = (Map<String, Object>) c.get("ewb");
        Map<String, Object> co = (Map<String, Object>) c.get("container");
        Map<String, Object> inv = (Map<String, Object>) c.get("invoice");
        Map<String, Object> fr = (Map<String, Object>) c.get("freight");
        String weightT = String.format("%.1f t", ((Number) co.get("weightKg")).intValue() / 1000.0);
        String lmTruck = lm.get("vehicle") == null ? "To be added (new revision)" : e(lm.get("vehicle"));
        String lmDriver = lm.get("vehicle") == null ? "" : e(lm.get("driver")) + " · " + e(lm.get("mobile"));

        String html = """
                <html><head><style>
                @page { size: A4; margin: 10mm; }
                body { font-family: "DejaVu Sans"; font-size: 9.5pt; color: #222; }
                .stamp { position: absolute; top: 60mm; left: 35mm; font-size: 44pt; color: #b33; opacity: .25;
                         border: 4px solid #b33; padding: 4mm 8mm; transform: rotate(-18deg); }
                table { width: 100%%; border-collapse: collapse; }
                td, th { border: 1px solid #ccc; padding: 4px 6px; vertical-align: top; text-align: left; }
                th { color: #555; font-weight: bold; background: #f6f4ee; }
                .noborder td { border: 0; padding: 0; }
                .k { font-size: 7.5pt; color: #777; letter-spacing: .5px; }
                .h1 { font-size: 13pt; font-weight: bold; }
                .lr { font-size: 14pt; font-weight: bold; white-space: nowrap; }
                .banner { border: 1px solid #b33; color: #b33; font-weight: bold; padding: 3px 6px; margin-bottom: 6px; }
                .mark { width: 34px; height: 34px; background: #55632F; color: #fff; text-align: center;
                        font-weight: bold; font-size: 13pt; line-height: 34px; }
                .sig td { height: 50px; vertical-align: bottom; color: #777; }
                .foot { margin-top: 6px; font-size: 7.5pt; color: #999; text-align: right; }
                .gap { height: 6px; }
                </style></head><body>
                %s
                <table class="noborder"><tr>
                  <td style="width:42px"><div class="mark">%s</div></td>
                  <td style="padding-left:8px"><div class="h1">%s</div><div>GSTIN %s · %s</div><div>%s · %s</div></td>
                  <td style="text-align:right;width:200px"><div class="k">LORRY RECEIPT</div><div class="lr">%s</div><div>Rev v%s · %s</div></td>
                </tr></table>
                <div class="gap"></div>
                <table><tr>
                  <td style="width:31%%"><div class="k">CONSIGNOR</div><b>%s</b><br/>%s<br/>GSTIN %s</td>
                  <td style="width:31%%"><div class="k">CONSIGNEE</div><b>%s</b><br/>%s<br/>GSTIN %s</td>
                  <td><table class="noborder"><tr><td style="width:84px"><img src="data:image/png;base64,%s" width="80" height="80"/></td>
                  <td style="padding-left:6px"><div class="k">TRACK THIS CONSIGNMENT</div>Scan for status and EWB validity.<br/><span style="font-size:6.5pt;word-wrap:break-word;color:#555">%s</span></td></tr></table></td>
                </tr></table>
                <div class="gap"></div>
                <table><tr><th>Leg</th><th>From → to</th><th>Truck</th><th>Driver</th></tr>
                  <tr><td>Leg 1 · first mile</td><td>%s → %s</td><td>%s</td><td>%s · %s</td></tr>
                  <tr><td>Leg 2 · last mile</td><td>%s → %s</td><td>%s</td><td>%s</td></tr>
                </table>
                <div class="gap"></div>
                <table><tr>
                  <td><div class="k">E-WAY BILL</div><b>%s</b><br/>Valid until %s</td>
                  <td><div class="k">CONTAINER</div><b>%s</b> · %sft<br/>Seal %s</td>
                  <td><div class="k">INVOICE</div><b>%s</b><br/>Declared value %s</td>
                </tr></table>
                <div class="gap"></div>
                <table><tr><th>Packages</th><th>Description</th><th>Actual weight</th><th>Charged weight</th><th>Payment</th></tr>
                  <tr><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td></tr></table>
                <div class="gap"></div>
                <table><tr>
                  <td style="width:30%%"><div class="k">FREIGHT · ROAD</div><b>%s</b><br/>Leg 1 %s · Leg 2 %s</td>
                  <td style="width:20%%"><div class="k">INSURANCE</div>At owner's risk</td>
                  <td><div class="k">REMARKS</div>—</td>
                </tr><tr><td colspan="3"><div class="k">TERMS</div>%s</td></tr></table>
                <div class="gap"></div>
                <table class="sig"><tr><td>Consignor's signature</td><td>Driver's signature</td><td>For %s</td></tr></table>
                <div class="foot">Powered by FreightFlow</div>
                </body></html>""".formatted(
                v.superseded() ? "<div class=\"banner\">SUPERSEDED · this version has been replaced by a later revision</div>"
                        + "<div class=\"stamp\">SUPERSEDED</div>" : "",
                e(initials((String) t.get("name"))), e(t.get("name")), e(t.get("gstin")), e(t.get("address")),
                e(t.get("phone")), e(t.get("email")),
                e(c.get("lrNo")), e(c.get("version")), e(c.get("date")),
                e(cr.get("name")), e(cr.get("city")), e(cr.get("gstin")),
                e(ce.get("name")), e(ce.get("city")), e(ce.get("gstin")),
                qr((String) c.get("trackingUrl")), e(c.get("trackingUrl")),
                e(fm.get("from")), e(fm.get("to")), e(fm.get("vehicle")), e(fm.get("driver")), e(fm.get("mobile")),
                e(lm.get("from")), e(lm.get("to")), lmTruck, lmDriver,
                e(ewb.get("no")), e(ewb.get("validUntil")),
                e(co.get("no")), e(co.get("size")), e(co.get("seal")),
                e(inv.get("no")), e(inv.get("value")),
                e(c.get("packages")), e(c.get("goods")), weightT, weightT, e(c.get("paymentMode")),
                e(fr.get("road")), e(fr.get("leg1")), e(fr.get("leg2")),
                e(c.get("terms")), e(t.get("name")));
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder b = new PdfRendererBuilder();
            b.useFastMode();
            b.useFont(() -> LrPdf.class.getResourceAsStream("/fonts/DejaVuSans.ttf"), "DejaVu Sans", 400,
                    com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle.NORMAL, true);
            b.useFont(() -> LrPdf.class.getResourceAsStream("/fonts/DejaVuSans-Bold.ttf"), "DejaVu Sans", 700,
                    com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle.NORMAL, true);
            b.withHtmlContent(html, null);
            b.toStream(out);
            b.run();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("LR PDF failed", ex);
        }
    }

    static String initials(String name) {
        String[] w = name.split(" ");
        return (w[0].substring(0, 1) + (w.length > 1 ? w[1].substring(0, 1) : "")).toUpperCase();
    }

    static String qr(String text) {
        try {
            var matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 240, 240, Map.of(EncodeHintType.MARGIN, 1));
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", png);
            return Base64.getEncoder().encodeToString(png.toByteArray());
        } catch (Exception ex) {
            throw new IllegalStateException("QR failed", ex);
        }
    }

    /** XML-escape for the XHTML template. */
    static String e(Object o) {
        if (o == null) return "";
        return o.toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
