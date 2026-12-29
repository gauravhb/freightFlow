package com.freightflow.rail;

import com.freightflow.booking.ContainerNo;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RAIL-012: reads an eT-RR PDF's text layer. Tolerant label matching; built against our own fixture until the sample
 * eT-RR (RR 282000012) is supplied, so the patterns may need adjusting for the real layout. Image-only PDFs have no
 * text and are rejected.
 */
public final class EtRrParser {
    private EtRrParser() {}

    public record Parsed(String rrNo, String fnr, String fromCode, String toCode, String rrDate, List<String> containers) {}

    private static final Pattern RR = Pattern.compile("\\bR\\.?\\s?R\\.?\\s*(?:No\\.?|Number)\\s*[:\\-]?\\s*(\\d{9})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern FNR = Pattern.compile("\\bFNR\\s*(?:No\\.?|Number)?\\s*[:\\-]?\\s*(\\d{11})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern FROM = Pattern.compile("\\bFrom(?:\\s+Station)?\\s*(?:Code)?\\s*[:\\-]\\s*([A-Z]{2,5})\\b");
    private static final Pattern TO = Pattern.compile("\\bTo(?:\\s+Station)?\\s*(?:Code)?\\s*[:\\-]\\s*([A-Z]{2,5})\\b");
    private static final Pattern DATE = Pattern.compile("\\bR\\.?\\s?R\\.?\\s*Date\\s*[:\\-]?\\s*(\\d{2}[-/.]\\d{2}[-/.]\\d{4})", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTAINER = Pattern.compile("\\b([A-Z]{4})\\s?(\\d{6})\\s?(\\d)\\b");

    /** Text of a PDF; throws IllegalArgumentException if it is not a readable PDF. */
    public static String text(byte[] pdf) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        } catch (Exception e) {
            throw new IllegalArgumentException("not a readable PDF", e);
        }
    }

    /** Parses eT-RR text; rrNo is null when no RR number is found. Containers keep only valid ISO 6346 numbers. */
    public static Parsed parse(String text) {
        String t = text == null ? "" : text;
        Set<String> containers = new LinkedHashSet<>();
        Matcher m = CONTAINER.matcher(t);
        while (m.find()) {
            String c = m.group(1) + m.group(2) + m.group(3);
            if (ContainerNo.valid(c)) containers.add(c);
        }
        return new Parsed(first(RR, t), first(FNR, t), first(FROM, t), first(TO, t), first(DATE, t), List.copyOf(containers));
    }

    private static String first(Pattern p, String t) {
        Matcher m = p.matcher(t);
        return m.find() ? m.group(1) : null;
    }
}
