package com.freightflow.rail;

import com.freightflow.booking.Booking;
import com.freightflow.booking.Stage;
import com.freightflow.common.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.time.Instant;
import java.util.*;

/**
 * RAIL-012: eT-RR upload. Upload = parse + store + preview (nothing linked); confirm = link every matched booking as
 * a manual link would (RAIL-004, rail Part B per EWB-011).
 */
@Service
public class EtRrService {
    static final int MAX_BYTES = 5 * 1024 * 1024;

    private final JdbcClient db;
    private final RailService rail;
    private final AuditService audit;
    private final AppClock clock;

    public EtRrService(JdbcClient db, RailService rail, AuditService audit, AppClock clock) {
        this.db = db;
        this.rail = rail;
        this.audit = audit;
        this.clock = clock;
    }

    /** status: MATCHED (will be linked), ALREADY_LINKED, UNMATCHED (with a reason), LINKED (after confirm). */
    public record Line(String containerNo, String status, Long bookingId, String bookingNo, String reason) {}

    public record Preview(long id, String fileName, String rrNo, String fnr, String fromCode, String toCode,
                          String fromTerminal, String toTerminal, String rrDate, boolean confirmed, List<Line> lines,
                          int matched, int alreadyLinked, int unmatched) {}

    @Transactional
    public Preview upload(long tenantId, String fileName, String pdfBase64, String actor) {
        if (pdfBase64 == null || pdfBase64.isBlank()) throw ApiException.invalid("FILE_REQUIRED", "Choose the eT-RR PDF.");
        byte[] pdf;
        try {
            pdf = Base64.getDecoder().decode(pdfBase64.replaceAll("\\s", ""));
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid("BAD_FILE", "The file could not be read.");
        }
        if (pdf.length > MAX_BYTES) throw ApiException.invalid("FILE_TOO_LARGE", "The eT-RR PDF can be at most 5 MB.");
        String text;
        try {
            text = EtRrParser.text(pdf);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid("NOT_PDF", "This is not a readable PDF.");
        }
        EtRrParser.Parsed p = EtRrParser.parse(text);
        if (p.rrNo() == null)
            throw ApiException.invalid("NO_RR", "No RR number found in this PDF. Is it an eT-RR? Scanned PDFs cannot be read.");
        if (p.containers().isEmpty()) throw ApiException.invalid("NO_CONTAINERS", "No container numbers found in this eT-RR.");
        String name = fileName == null || fileName.isBlank() ? "eT-RR.pdf" : fileName.trim();
        long id = db.sql("""
                insert into rr_upload(tenant_id, file_name, pdf, rr_no, fnr, from_code, to_code, rr_date, containers,
                  uploaded_by, uploaded_at) values (?,?,?,?,?,?,?,?,?::text[],?,?) returning id""")
                .params(tenantId, name, pdf, p.rrNo(), p.fnr(), nz(p.fromCode()), nz(p.toCode()), nz(p.rrDate()),
                        "{" + String.join(",", p.containers()) + "}", actor, Db.ts(clock.instant()))
                .query(Long.class).single();
        audit.log(tenantId, actor, "eT-RR uploaded", null, "RR " + p.rrNo() + " · " + p.containers().size() + " containers", name);
        return preview(tenantId, id);
    }

    private record Upload(long id, String fileName, String rrNo, String fnr, String fromCode, String toCode, String rrDate,
                          List<String> containers, Instant confirmedAt) {}

    private Upload load(long tenantId, long id) {
        return db.sql("select * from rr_upload where tenant_id = ? and id = ?").params(tenantId, id)
                .query((rs, n) -> {
                    Array a = rs.getArray("containers");
                    return new Upload(rs.getLong("id"), rs.getString("file_name"), rs.getString("rr_no"), rs.getString("fnr"),
                            rs.getString("from_code"), rs.getString("to_code"), rs.getString("rr_date"),
                            List.of((String[]) a.getArray()), Db.instant(rs, "confirmed_at"));
                })
                .optional().orElseThrow(() -> ApiException.notFound("eT-RR upload"));
    }

    /** Matching against the tenant's own open bookings only; other tenants' containers are simply unmatched. */
    public Preview preview(long tenantId, long id) {
        Upload u = load(tenantId, id);
        String fromT = Places.terminalByCode(u.fromCode()).orElse(null);
        String toT = Places.terminalByCode(u.toCode()).orElse(null);
        List<Line> lines = new ArrayList<>();
        for (String c : u.containers()) {
            Booking b = db.sql("select * from booking where tenant_id = ? and container_no = ? and stage <> 'delivered'")
                    .params(tenantId, c).query(Booking::map).optional().orElse(null);
            if (b == null) { lines.add(new Line(c, "UNMATCHED", null, null, "No open booking")); continue; }
            String rr = b.rakeId() == null ? null : rail.rake(b.rakeId()).rrNo();
            if (u.rrNo().equals(rr)) { lines.add(new Line(c, u.confirmedAt() != null ? "LINKED" : "ALREADY_LINKED", b.id(), b.bookingNo(), null)); continue; }
            if (b.stage() != Stage.road1 && b.stage() != Stage.terminal) {
                lines.add(new Line(c, "UNMATCHED", b.id(), b.bookingNo(), "Booking is " + b.stage().label().toLowerCase(Locale.ROOT)));
                continue;
            }
            if ((fromT != null && !fromT.equals(b.originTerminal())) || (toT != null && !toT.equals(b.destTerminal()))) {
                lines.add(new Line(c, "UNMATCHED", b.id(), b.bookingNo(), "Booking route is " + b.originTerminal() + " → " + b.destTerminal()));
                continue;
            }
            lines.add(new Line(c, "MATCHED", b.id(), b.bookingNo(), null));
        }
        int matched = (int) lines.stream().filter(l -> l.status().equals("MATCHED")).count();
        int already = (int) lines.stream().filter(l -> l.status().equals("ALREADY_LINKED") || l.status().equals("LINKED")).count();
        return new Preview(u.id(), u.fileName(), u.rrNo(), u.fnr(), u.fromCode(), u.toCode(), fromT, toT, u.rrDate(),
                u.confirmedAt() != null, lines, matched, already, lines.size() - matched - already);
    }

    /** Links every matched booking; FNR typed by Ops when the eT-RR does not print it. */
    @Transactional
    public Preview confirm(long tenantId, long id, String fnrTyped, String actor) {
        Upload u = load(tenantId, id);
        if (u.confirmedAt() != null) throw ApiException.conflict("ALREADY_CONFIRMED", "This eT-RR has already been confirmed.");
        String fnr = u.fnr() != null ? u.fnr() : fnrTyped == null ? "" : fnrTyped.replaceAll("\\s", "");
        if (!fnr.matches("\\d{11}")) throw ApiException.invalid("INVALID_FNR", "Enter the 11-digit FNR.");
        Preview p = preview(tenantId, id);
        if (p.matched() == 0) throw ApiException.conflict("NOTHING_TO_LINK", "None of the containers can be linked.");
        for (Line l : p.lines())
            if (l.status().equals("MATCHED"))
                rail.link(tenantId, l.bookingId(), u.rrNo(), fnr, u.fromCode(), u.id(), actor);
        db.sql("update rr_upload set fnr = ?, confirmed_by = ?, confirmed_at = ? where id = ?")
                .params(fnr, actor, Db.ts(clock.instant()), id).update();
        audit.log(tenantId, actor, "eT-RR confirmed", null, "RR " + u.rrNo() + " · " + p.matched() + " linked", u.fileName());
        return preview(tenantId, id);
    }

    private static String nz(String s) { return s == null ? "" : s; }
}
