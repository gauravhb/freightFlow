package com.freightflow.ewb;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freightflow.booking.Booking;
import com.freightflow.booking.Stage;
import com.freightflow.common.*;
import com.freightflow.tenancy.TenantService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** e-Way Bill fetch and Part B filing through the GSP (docs/specs/ewb.md). */
@Service
public class EwbService {
    /** EWB-006: retry delays after the 1st, 2nd and 3rd transient failure. */
    static final List<Duration> BACKOFF = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15));
    static final List<String> LEG_ORDER = List.of("road1", "rail", "road2");

    private final JdbcClient db;
    private final GspClient gsp;
    private final TenantService tenants;
    private final AuditService audit;
    private final AppClock clock;
    private final ObjectMapper json;
    private final BookingBlocks blocks;

    public EwbService(JdbcClient db, GspClient gsp, TenantService tenants, AuditService audit, AppClock clock,
                      ObjectMapper json, BookingBlocks blocks) {
        this.blocks = blocks;
        this.db = db;
        this.gsp = gsp;
        this.tenants = tenants;
        this.audit = audit;
        this.clock = clock;
        this.json = json;
    }

    public record Ewb(long id, long tenantId, long bookingId, String ewbNo, Instant generatedAt, Instant expiresAt,
                      int distanceKm, String transporterGstin, boolean autoExtend, String status) {}

    /** {@code ref} = vehicle or RR as printed; {@code docNo} = what was sent to the portal (EWB-011). */
    public record PartB(long id, String leg, String mode, String ref, String docNo, String fromPlace, String status,
                        int attempts, String lastError, Instant nextTryAt, Instant createdAt, Instant filedAt,
                        String filedBy, String portalAlertCode, String portalAlertMsg, Instant portalAlertAt) {}

    /** What Part B should show for the container's current stage. */
    public record Expected(String leg, String mode, String ref) {}

    // ---------- fetch ----------

    /** EWB-001, EWB-002: fetch through the GSP and check the tenant is the transporter. */
    public GspClient.EwbInfo fetchForBooking(long tenantId, String ewbNo, String actor) {
        String no = ewbNo == null ? "" : ewbNo.replaceAll("\\s", "");
        if (!no.matches("\\d{12}")) throw ApiException.invalid("BAD_EWB_NO", "Enter the 12-digit e-Way Bill number.");
        TenantService.Tenant t = tenants.tenant(tenantId);
        GspClient.EwbInfo info;
        try {
            info = call(tenantId, "FETCH", no, Map.of("ewbNo", no), () -> gsp.fetch(t.gstin(), no));
        } catch (GspException e) {
            if (e.isTransient()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GSP_UNAVAILABLE",
                    "The e-Way Bill system did not respond. Please try again.");
            throw ApiException.invalid(e.code(), e.getMessage());
        }
        if (!t.gstin().equalsIgnoreCase(info.transporterGstin())) {
            blocks.record(tenantId, info, actor); // EXC-008
            audit.log(tenantId, actor, "Booking blocked: not transporter", null, "EWB " + no, info.transporterGstin());
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_TRANSPORTER",
                    shortName(t.name()) + " is not the assigned transporter on this e-Way Bill. The EWB names "
                            + info.transporterName() + " (" + info.transporterGstin() + ") as transporter. FreightFlow cannot "
                            + "update Part B for this EWB, so the booking cannot go ahead. Ask the consignor ("
                            + info.consignor().name() + ") to assign GSTIN " + t.gstin()
                            + " on the EWB portal, then fetch again.");
        }
        return info;
    }

    static String shortName(String tenantName) { return tenantName.split(" ")[0]; }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void create(long tenantId, long bookingId, GspClient.EwbInfo info, boolean autoExtend) {
        db.sql("""
                insert into ewb(tenant_id, booking_id, ewb_no, generated_at, expires_at, distance_km, transporter_gstin, auto_extend)
                values (?,?,?,?,?,?,?,?)""")
                .params(tenantId, bookingId, info.ewbNo(), Db.ts(info.generatedAt()), Db.ts(info.validUntil()),
                        info.distanceKm(), info.transporterGstin(), autoExtend)
                .update();
    }

    public Ewb forBooking(long bookingId) {
        return db.sql("select * from ewb where booking_id = ?").param(bookingId).query((rs, n) -> new Ewb(
                        rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("booking_id"), rs.getString("ewb_no"),
                        Db.instant(rs, "generated_at"), Db.instant(rs, "expires_at"), rs.getInt("distance_km"),
                        rs.getString("transporter_gstin"), rs.getBoolean("auto_extend"), rs.getString("status")))
                .optional().orElseThrow(() -> ApiException.notFound("e-Way Bill"));
    }

    public List<PartB> partB(long ewbId) {
        return db.sql("select * from ewb_partb where ewb_id = ? order by created_at, id").param(ewbId)
                .query((rs, n) -> new PartB(rs.getLong("id"), rs.getString("leg"), rs.getString("mode"),
                        rs.getString("ref"), rs.getString("doc_no"), rs.getString("from_place"), rs.getString("status"),
                        rs.getInt("attempts"), rs.getString("last_error"), Db.instant(rs, "next_try_at"),
                        Db.instant(rs, "created_at"), Db.instant(rs, "filed_at"), rs.getString("filed_by"),
                        rs.getString("portal_alert_code"), rs.getString("portal_alert_msg"),
                        Db.instant(rs, "portal_alert_at")))
                .list();
    }

    /** A place the EWB recorded (Part B or extension) and when (LOC-009). */
    public record FiledPlace(Instant at, String place) {}

    /** Every place the EWB recorded for this booking, oldest first: filed Part B rows and extensions. */
    public List<FiledPlace> filedPlaces(long bookingId) {
        return db.sql("""
                select p.filed_at as at, p.from_place as place from ewb_partb p join ewb e on e.id = p.ewb_id
                  where e.booking_id = ? and p.status = 'FILED'
                union all
                select x.filed_at, x.from_place from ewb_extension x join ewb e on e.id = x.ewb_id where e.booking_id = ?
                order by 1""")
                .params(bookingId, bookingId)
                .query((rs, n) -> new FiledPlace(Db.instant(rs, "at"), rs.getString("place"))).list();
    }

    // ---------- Part B ----------

    /** EWB-003: the conveyance Part B must show for this stage. */
    public static Expected expected(Booking b, String rrNo) {
        return switch (b.stage()) {
            case road1, terminal -> new Expected("road1", "ROAD", b.fmVehicle());
            case rail, arrived -> new Expected("rail", "RAIL", rrNo);
            case road2, delivered -> new Expected("road2", "ROAD", b.lmVehicle());
        };
    }

    /** Latest successfully filed Part B entry, if any. */
    public PartB lastFiled(long ewbId) {
        return partB(ewbId).stream().filter(p -> "FILED".equals(p.status()))
                .reduce((a, c) -> c).orElse(null);
    }

    /** Road legs: the document number is the vehicle number. */
    @Transactional
    public PartB file(Booking b, String leg, String ref, String fromPlace, String actor) {
        return file(b, leg, ref, ref, fromPlace, actor);
    }

    /**
     * EWB-004/005/006: file a Part B update for a leg. Coalesces repeats; transient failures are
     * kept PENDING for retry; rejections are FAILED. Never throws for GSP failures.
     * {@code docNo} is what the portal receives (EWB-011: built RR number on rail).
     */
    @Transactional
    public PartB file(Booking b, String leg, String ref, String docNo, String fromPlace, String actor) {
        Ewb e = forBooking(b.id());
        String mode = "rail".equals(leg) ? "RAIL" : "ROAD";
        List<PartB> rows = partB(e.id());
        PartB last = rows.stream().filter(p -> "FILED".equals(p.status())).reduce((a, c) -> c).orElse(null);
        if (last != null && last.mode().equals(mode) && last.ref().equals(ref)) return last; // nothing changed
        int newIdx = LEG_ORDER.indexOf(leg);
        boolean laterLegExists = rows.stream().anyMatch(p -> LEG_ORDER.indexOf(p.leg()) > newIdx);
        if (laterLegExists) throw ApiException.conflict("PARTB_ORDER", "Part B must follow road → rail → road.");
        String key = e.ewbNo() + "|" + leg + "|" + sha(mode + "|" + ref);
        db.sql("""
                insert into ewb_partb(tenant_id, ewb_id, leg, mode, ref, doc_no, from_place, status, created_at, filed_by, idem_key)
                values (?,?,?,?,?,?,?,'PENDING',?,?,?) on conflict (idem_key) do nothing""")
                .params(b.tenantId(), e.id(), leg, mode, ref, docNo, fromPlace, Db.ts(clock.instant()), actor, key).update();
        long id = db.sql("select id from ewb_partb where idem_key = ?").param(key).query(Long.class).single();
        return attempt(id, actor);
    }

    /** One filing attempt for a stored Part B row. */
    @Transactional
    public PartB attempt(long partbId, String actor) {
        record Row(long tenantId, String ewbNo, String mode, String ref, String fromPlace, String status, int attempts, String leg) {}
        // ref below is the document number sent to the portal (doc_no; equals the vehicle on road)
        Row r = db.sql("""
                select p.*, e.ewb_no from ewb_partb p join ewb e on e.id = p.ewb_id where p.id = ? for update of p""")
                .param(partbId)
                .query((rs, n) -> new Row(rs.getLong("tenant_id"), rs.getString("ewb_no"), rs.getString("mode"),
                        rs.getString("doc_no") != null ? rs.getString("doc_no") : rs.getString("ref"), rs.getString("from_place"), rs.getString("status"), rs.getInt("attempts"),
                        rs.getString("leg")))
                .single();
        if (!"FILED".equals(r.status())) {
            Instant now = clock.instant();
            String gstin = tenants.tenant(r.tenantId()).gstin();
            var req = new GspClient.PartBRequest(r.ewbNo(), r.mode(), r.ref(), r.fromPlace(),
                    "rail".equals(r.leg()) ? "Transshipment" : "Vehicle change");
            Long bookingId = bookingOf(partbId);
            try {
                call(r.tenantId(), "PARTB", r.ewbNo(), req, () -> gsp.updatePartB(gstin, req));
                db.sql("update ewb_partb set status='FILED', filed_at=?, filed_by=?, attempts=?, last_error=null, next_try_at=null where id=?")
                        .params(Db.ts(now), actor, r.attempts() + 1, partbId).update();
                audit.log(r.tenantId(), actor, "Part B updated", bookingId,
                        "UPDATEPARTB ewbNo=" + r.ewbNo() + " mode=" + r.mode() + " ref=" + r.ref(), "Success");
                if ("RAIL".equals(r.mode())) readBackRrAlert(partbId, r.tenantId(), gstin, r.ewbNo(), bookingId, actor);
            } catch (GspException ex) {
                int attempts = r.attempts() + 1;
                boolean retry = ex.isTransient() && attempts <= BACKOFF.size();
                db.sql("update ewb_partb set status=?, attempts=?, last_error=?, next_try_at=? where id=?")
                        .params(retry ? "PENDING" : "FAILED", attempts, ex.getMessage(),
                                retry ? Db.ts(now.plus(BACKOFF.get(attempts - 1))) : null, partbId)
                        .update();
                audit.log(r.tenantId(), actor, "Part B update failed", bookingId,
                        "UPDATEPARTB ewbNo=" + r.ewbNo() + " ref=" + r.ref(), ex.code() + ": " + ex.getMessage());
            }
        }
        return partB(db.sql("select ewb_id from ewb_partb where id=?").param(partbId).query(Long.class).single())
                .stream().filter(p -> p.id() == partbId).findFirst().orElseThrow();
    }

    /** EWB-012: after a rail Part B, read the portal's RR validation alert back and store it on the row. */
    private void readBackRrAlert(long partbId, long tenantId, String gstin, String ewbNo, Long bookingId, String actor) {
        GspClient.RrAlert alert;
        try {
            alert = call(tenantId, "RRALERT", ewbNo, Map.of("ewbNo", ewbNo), () -> gsp.rrAlert(gstin, ewbNo));
        } catch (GspException ex) {
            return; // read-back is best effort; the next filing reads again
        }
        if (alert == null) return;
        db.sql("update ewb_partb set portal_alert_code=?, portal_alert_msg=?, portal_alert_at=? where id=?")
                .params(alert.code(), alert.message(), Db.ts(clock.instant()), partbId).update();
        audit.log(tenantId, actor, "RR portal alert", bookingId, "EWB " + ewbNo, alert.code() + ": " + alert.message());
    }

    private Long bookingOf(long partbId) {
        return db.sql("select e.booking_id from ewb_partb p join ewb e on e.id = p.ewb_id where p.id = ?")
                .param(partbId).query(Long.class).single();
    }

    /** Job: retry PENDING Part B rows whose backoff has passed. */
    public int retryDue() {
        List<Long> due = db.sql("select id from ewb_partb where status='PENDING' and next_try_at is not null and next_try_at <= ? order by id")
                .param(Db.ts(clock.instant())).query(Long.class).list();
        due.forEach(id -> attempt(id, "Part B retry"));
        return due.size();
    }

    /**
     * EWB-007: the user's "File Part B" action. Files what the current stage needs, retrying a
     * failed row immediately. Returns the row; throws with the portal message if it fails.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public PartB fileExpectedNow(Booking b, String rrNo, String railDocNo, String fromPlace, String actor) {
        Expected x = expected(b, rrNo);
        if (x.ref() == null) throw ApiException.conflict("NOTHING_TO_FILE", "There is no conveyance to file yet.");
        Ewb e = forBooking(b.id());
        PartB existing = partB(e.id()).stream().filter(p -> p.leg().equals(x.leg()) && p.ref().equals(x.ref()))
                .reduce((a, c) -> c).orElse(null);
        PartB result;
        if (existing != null && !"FILED".equals(existing.status())) {
            db.sql("update ewb_partb set status='PENDING', attempts=0, next_try_at=null where id=?").param(existing.id()).update();
            result = attempt(existing.id(), actor);
        } else {
            result = file(b, x.leg(), x.ref(), "rail".equals(x.leg()) ? railDocNo : x.ref(), fromPlace, actor);
        }
        if (!"FILED".equals(result.status()))
            throw new ApiException(HttpStatus.BAD_GATEWAY, "PARTB_NOT_FILED",
                    result.lastError() == null ? "Part B could not be filed." : result.lastError());
        return result;
    }

    @Transactional
    public void setAutoExtend(long bookingId, boolean on) {
        db.sql("update ewb set auto_extend = ? where booking_id = ?").params(on, bookingId).update();
    }

    @Transactional
    public void close(long bookingId) {
        db.sql("update ewb set status='CLOSED' where booking_id = ?").param(bookingId).update();
    }

    @Transactional
    public void setExpiry(long ewbId, Instant expiry) {
        db.sql("update ewb set expires_at = ? where id = ?").params(Db.ts(expiry), ewbId).update();
    }

    // ---------- GSP call log (EWB-008) ----------

    /** Calls the GSP and records request, response, error and duration in gsp_call. */
    public <T> T call(long tenantId, String op, String ewbNo, Object request, Supplier<T> fn) {
        long start = System.nanoTime();
        try {
            T res = fn.get();
            logCall(tenantId, op, ewbNo, request, res, true, null, start);
            return res;
        } catch (GspException e) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("code", e.code());
            err.put("message", e.getMessage());
            logCall(tenantId, op, ewbNo, request, err, false, e.code(), start);
            throw e;
        }
    }

    private void logCall(long tenantId, String op, String ewbNo, Object req, Object res, boolean ok, String code, long start) {
        try {
            db.sql("""
                    insert into gsp_call(tenant_id, at, operation, ewb_no, request, response, ok, error_code, duration_ms)
                    values (?,?,?,?,?::jsonb,?::jsonb,?,?,?)""")
                    .params(tenantId, Db.ts(clock.instant()), op, ewbNo, json.writeValueAsString(req),
                            json.writeValueAsString(res), ok, code, (int) ((System.nanoTime() - start) / 1_000_000))
                    .update();
        } catch (Exception e) {
            throw new IllegalStateException("Could not log GSP call", e);
        }
    }

    static String sha(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Stage helper used by other modules. */
    public static boolean isRailStage(Stage s) { return s == Stage.rail || s == Stage.arrived; }
}
