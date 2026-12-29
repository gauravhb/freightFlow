package com.freightflow.extension;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.booking.Stage;
import com.freightflow.common.*;
import com.freightflow.ewb.EwbService;
import com.freightflow.ewb.GspClient;
import com.freightflow.ewb.GspException;
import com.freightflow.ewb.Validity;
import com.freightflow.location.LocationService;
import com.freightflow.rail.RailService;
import com.freightflow.tenancy.TenantService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Auto-extension of e-Way Bills (docs/specs/auto-extend.md). */
@Service
public class ExtensionService {
    public static final String ENGINE = "Auto-extend engine";
    /** EXT-008: attempts per expiry cycle before the engine gives up and raises an exception. */
    static final int MAX_ATTEMPTS = 3;

    private final JdbcClient db;
    private final BookingRepo bookings;
    private final EwbService ewbs;
    private final GspClient gsp;
    private final LocationService locations;
    private final RailService rail;
    private final TenantService tenants;
    private final AuditService audit;
    private final AppClock clock;

    public ExtensionService(JdbcClient db, BookingRepo bookings, EwbService ewbs, GspClient gsp,
                            LocationService locations, RailService rail, TenantService tenants, AuditService audit,
                            AppClock clock) {
        this.db = db;
        this.bookings = bookings;
        this.ewbs = ewbs;
        this.gsp = gsp;
        this.locations = locations;
        this.rail = rail;
        this.tenants = tenants;
        this.audit = audit;
        this.clock = clock;
    }

    public record Extension(Instant filedAt, String fromPlace, String fromState, String fromPin, int remainingKm,
                            String reason, String reasonCode, String remarks, String docNo, Instant oldExpiry,
                            Instant newExpiry, String filedBy, String gspRef) {}

    public record Failure(Instant expiry, String code, String message, int attempts, Instant firstAt, Instant lastAt) {}

    public List<Extension> log(long ewbId) {
        return db.sql("select * from ewb_extension where ewb_id = ? order by filed_at").param(ewbId)
                .query((rs, n) -> new Extension(Db.instant(rs, "filed_at"), rs.getString("from_place"),
                        rs.getString("from_state"), rs.getString("from_pin"), rs.getInt("remaining_km"),
                        rs.getString("reason"), rs.getString("reason_code"), rs.getString("remarks"), rs.getString("doc_no"),
                        Db.instant(rs, "old_expiry"), Db.instant(rs, "new_expiry"), rs.getString("filed_by"),
                        rs.getString("gsp_ref")))
                .list();
    }

    /** The failure for the EWB's current expiry, if any. */
    public Failure failure(long ewbId, Instant expiry) {
        return db.sql("select * from ewb_extension_failure where ewb_id = ? and expiry = ?").params(ewbId, Db.ts(expiry))
                .query((rs, n) -> new Failure(Db.instant(rs, "expiry"), rs.getString("code"), rs.getString("message"),
                        rs.getInt("attempts"), Db.instant(rs, "first_at"), Db.instant(rs, "last_at")))
                .optional().orElse(null);
    }

    /** EXT-008: failed for good (needs a person). */
    public boolean failedForGood(long ewbId, Instant expiry) {
        Failure f = failure(ewbId, expiry);
        return f != null && f.attempts() >= MAX_ATTEMPTS;
    }

    /** EXT-003: remaining road+rail distance from where the container is now, never more than the EWB's distance. */
    public int remainingKm(Booking b) {
        return Math.min(rawRemainingKm(b), b.distanceKm());
    }

    /** Remaining distance by stage (as in the prototype), before the EWB cap. */
    int rawRemainingKm(Booking b) {
        return switch (b.stage()) {
            case road1 -> b.firstMileKm() + b.railKm() + b.lastMileKm();
            case terminal -> b.railKm() + b.lastMileKm();
            case rail -> (int) Math.round(b.railKm() * (1 - railProgress(b))) + b.lastMileKm();
            case arrived -> b.lastMileKm();
            case road2 -> Math.max(5, Math.round(b.lastMileKm() / 2f));
            case delivered -> 0;
        };
    }

    private double railProgress(Booking b) {
        if (b.rakeId() == null) return 0;
        RailService.Rake r = rail.rake(b.rakeId());
        if (r.departedAt() == null || r.eta() == null) return 0;
        double total = Duration.between(r.departedAt(), r.eta()).toMinutes();
        double done = Duration.between(r.departedAt(), clock.instant()).toMinutes();
        return total <= 0 ? 1 : Math.max(0, Math.min(1, done / total));
    }

    /** EXT-004. */
    static String reason(Stage s) { return s.onTruck() ? "In transit" : "Transshipment"; }

    /**
     * EXT-012 conveyance and reason for the container's stage. Mapping to be verified in the GSP sandbox:
     * truck = in movement by road, reason 99 Others; terminal = in transit (warehouse), reason 4 Transshipment;
     * rail = in movement by rail with the rail document number, reason 4.
     */
    record Conveyance(String consignmentStatus, String transitType, String mode, String vehicleNo, String docNo,
                      String reasonCode, String remarks) {}

    static Conveyance conveyance(Booking b, String railDocNo) {
        return switch (b.stage()) {
            case road1 -> new Conveyance("M", "", "ROAD", b.fmVehicle(), "", "99", "In transit by road");
            case road2, delivered -> new Conveyance("M", "", "ROAD", b.lmVehicle(), "", "99", "In transit by road");
            case terminal, arrived -> new Conveyance("T", "W", "", "", "", "4", "Transshipment at terminal");
            case rail -> new Conveyance("M", "", "RAIL", "", railDocNo == null ? "" : railDocNo, "4", "In transit by rail");
        };
    }

    /**
     * Files one extension now (engine, manual or retry). EXT-003, EXT-004, EXT-006, EXT-009.
     * Returns the extension, or null if the GSP failed (failure is recorded).
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Extension extend(Booking b, String actor) {
        EwbService.Ewb e = ewbs.forBooking(b.id());
        Instant now = clock.instant();
        if (!b.stage().isOpen()) throw ApiException.conflict("BOOKING_CLOSED", "This booking is delivered."); // EXT-011
        if (!Validity.windowOpen(e.expiresAt(), now))
            throw ApiException.conflict("OUTSIDE_WINDOW", "Extension is allowed only from 8 hours before to 8 hours after expiry ("
                    + Ist.formatDateTime(Validity.windowOpens(e.expiresAt())) + " to "
                    + Ist.formatDateTime(Validity.windowCloses(e.expiresAt())) + ").");
        int km = remainingKm(b);
        LocationService.PlaceNow here = locations.currentForExtension(b);
        String from = here.place();
        String reason = reason(b.stage());
        Conveyance cv = conveyance(b, b.rakeId() == null ? null : rail.rake(b.rakeId()).docNo());
        String remarks = here.note() == null ? cv.remarks() : cv.remarks() + " (" + here.note() + ")";
        Instant newExpiry = Validity.expiry(now, km);
        String gstin = tenants.tenant(b.tenantId()).gstin();
        var req = new GspClient.ExtendRequest(e.ewbNo(), from, here.state(), here.pin(), km, cv.consignmentStatus(),
                cv.transitType(), cv.mode(), cv.vehicleNo(), cv.docNo(), cv.reasonCode(), remarks, newExpiry);
        try {
            GspClient.ExtendResult res = ewbs.call(b.tenantId(), "EXTEND", e.ewbNo(), req, () -> gsp.extend(gstin, req));
            int ins = db.sql("""
                    insert into ewb_extension(tenant_id, ewb_id, filed_at, from_place, from_state, from_pin, remaining_km,
                      reason, reason_code, remarks, doc_no, old_expiry, new_expiry, filed_by, gsp_ref)
                    values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) on conflict (ewb_id, old_expiry) do nothing""")
                    .params(b.tenantId(), e.id(), Db.ts(now), from, here.state(), here.pin(), km, reason, cv.reasonCode(),
                            remarks, cv.docNo().isEmpty() ? cv.vehicleNo() : cv.docNo(), Db.ts(e.expiresAt()),
                            Db.ts(res.validUntil()), actor, res.reference()).update();
            if (ins == 0) return null; // already filed for this expiry (EXT-006)
            ewbs.setExpiry(e.id(), res.validUntil());
            audit.log(b.tenantId(), actor, "EWB validity extended", b.id(), "EXTENDVALIDITY ewbNo=" + e.ewbNo()
                    + " fromPlace=" + from + " " + here.state() + " " + here.pin() + " remainingKm=" + km + " reason="
                    + cv.reasonCode() + " " + reason,
                    "Success · valid until " + Ist.formatDateTime(res.validUntil()));
            return new Extension(now, from, here.state(), here.pin(), km, reason, cv.reasonCode(), remarks,
                    cv.docNo().isEmpty() ? cv.vehicleNo() : cv.docNo(), e.expiresAt(), res.validUntil(), actor, res.reference());
        } catch (GspException ex) {
            db.sql("""
                    insert into ewb_extension_failure(tenant_id, ewb_id, expiry, code, message, attempts, first_at, last_at)
                    values (?,?,?,?,?,?,?,?)
                    on conflict (ewb_id, expiry) do update set code = excluded.code, message = excluded.message,
                      attempts = ewb_extension_failure.attempts + excluded.attempts, last_at = excluded.last_at""")
                    .params(b.tenantId(), e.id(), Db.ts(e.expiresAt()), ex.code(), ex.getMessage(),
                            ex.isTransient() ? 1 : MAX_ATTEMPTS, Db.ts(now), Db.ts(now)).update();
            audit.log(b.tenantId(), actor, "EWB extension failed", b.id(), "EXTENDVALIDITY ewbNo=" + e.ewbNo(),
                    ex.code() + ": " + ex.getMessage());
            return null;
        }
    }

    /** EXT-005..EXT-007, EXT-010: one engine pass over every open booking of every tenant. */
    public int runEngine() {
        Instant now = clock.instant();
        int filed = 0;
        for (Booking b : bookings.openAll()) {
            EwbService.Ewb e = ewbs.forBooking(b.id());
            if (!e.autoExtend() || !Validity.windowOpen(e.expiresAt(), now)) continue;
            if (failedForGood(e.id(), e.expiresAt())) continue;
            if (extend(b, ENGINE) != null) filed++;
        }
        return filed;
    }

    /** EXT-008: the user's Retry / manual extend. Clears the failure count, then files. */
    @Transactional(noRollbackFor = ApiException.class)
    public Extension extendNow(long tenantId, long bookingId, String actor) {
        Booking b = bookings.get(tenantId, bookingId);
        EwbService.Ewb e = ewbs.forBooking(b.id());
        db.sql("update ewb_extension_failure set attempts = 0 where ewb_id = ? and expiry = ?")
                .params(e.id(), Db.ts(e.expiresAt())).update();
        Extension x = extend(b, actor);
        if (x == null) {
            Failure f = failure(e.id(), e.expiresAt());
            db.sql("update ewb_extension_failure set attempts = ? where ewb_id = ? and expiry = ?")
                    .params(MAX_ATTEMPTS, e.id(), Db.ts(e.expiresAt())).update();
            throw new ApiException(HttpStatus.BAD_GATEWAY, "EXTENSION_FAILED",
                    f == null ? "The extension could not be filed." : f.message());
        }
        return x;
    }

    @Transactional
    public void setAuto(long tenantId, long bookingId, boolean on, String actor) {
        Booking b = bookings.get(tenantId, bookingId);
        ewbs.setAutoExtend(b.id(), on);
        audit.log(tenantId, actor, on ? "Auto-extend switched on" : "Auto-extend switched off", b.id(), b.ewbNo(), "Saved");
    }

    // ---------- views ----------

    public record Upcoming(long bookingId, String containerNo, String ewbNo, String stage, Instant expiresAt,
                           Instant windowOpens, Instant windowCloses, boolean windowOpen, boolean autoExtend,
                           String status, String statusTone, String failure) {}

    /** Status label for an open EWB (Auto-extend screen, control tower). */
    public Upcoming upcoming(Booking b) {
        EwbService.Ewb e = ewbs.forBooking(b.id());
        Instant now = clock.instant();
        boolean open = Validity.windowOpen(e.expiresAt(), now);
        Failure f = failure(e.id(), e.expiresAt());
        boolean failed = f != null && f.attempts() >= MAX_ATTEMPTS;
        List<Extension> log = log(e.id());
        Extension last = log.isEmpty() ? null : log.get(log.size() - 1);
        String status, tone;
        if (failed) { status = "Failed · " + f.message(); tone = "r"; }
        else if (!e.autoExtend() && open) { status = "Window open · auto-extend off"; tone = "r"; }
        else if (!e.autoExtend()) { status = "Auto-extend off"; tone = "a"; }
        else if (open) { status = "Window open · extending"; tone = "a"; }
        else if (last != null && Duration.between(last.filedAt(), now).toHours() < 24) {
            status = "Extended to " + Ist.formatDateTime(e.expiresAt()); tone = "g"; }
        else if (Duration.between(now, e.expiresAt()).toHours() < 24) {
            status = "Auto-extends from " + Ist.formatDateTime(Validity.windowOpens(e.expiresAt())); tone = "n"; }
        else { status = "Valid"; tone = "g"; }
        return new Upcoming(b.id(), b.containerNo(), e.ewbNo(), b.stage().label(), e.expiresAt(),
                Validity.windowOpens(e.expiresAt()), Validity.windowCloses(e.expiresAt()), open, e.autoExtend(), status,
                tone, failed ? f.message() : null);
    }

    public List<Upcoming> upcoming(long tenantId) {
        List<Upcoming> out = new ArrayList<>();
        for (Booking b : bookings.open(tenantId)) out.add(upcoming(b));
        out.sort((a, c) -> a.expiresAt().compareTo(c.expiresAt()));
        return out;
    }

    public record LogRow(long bookingId, String containerNo, Instant filedAt, String fromPlace, int remainingKm,
                         Instant newExpiry, String filedBy) {}

    public List<LogRow> recentLog(long tenantId, int limit) {
        return db.sql("""
                select x.*, b.id as bid, b.container_no from ewb_extension x
                join ewb e on e.id = x.ewb_id join booking b on b.id = e.booking_id
                where x.tenant_id = ? order by x.filed_at desc, x.id desc limit ?""")
                .params(tenantId, limit)
                .query((rs, n) -> new LogRow(rs.getLong("bid"), rs.getString("container_no"), Db.instant(rs, "filed_at"),
                        rs.getString("from_place"), rs.getInt("remaining_km"), Db.instant(rs, "new_expiry"),
                        rs.getString("filed_by")))
                .list();
    }
}
