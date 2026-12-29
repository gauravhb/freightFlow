package com.freightflow.exception;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.booking.Stage;
import com.freightflow.common.*;
import com.freightflow.ewb.BookingBlocks;
import com.freightflow.ewb.EwbService;
import com.freightflow.ewb.Validity;
import com.freightflow.extension.ExtensionService;
import com.freightflow.location.LocationService;
import com.freightflow.rail.RailService;
import com.freightflow.tenancy.TenantService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** The eight exception types, computed from current state (docs/specs/exceptions.md). */
@Service
public class ExceptionService {
    /** EXC-001..EXC-008, in list order (EXC-014). */
    public static final List<String> ORDER = List.of("PARTB", "EXPIRING", "WINDOW_OFF", "LAPSED", "STALE", "DWELL",
            "RR_ALERT", "NOT_ASSIGNED");
    static final Map<String, String> TITLE = Map.of("PARTB", "EWB gap", "EXPIRING", "EWB expiring in under 24 h",
            "WINDOW_OFF", "Window open, auto-extend off", "LAPSED", "EWB lapsed", "STALE", "Location stale",
            "DWELL", "Dwell over free time", "RR_ALERT", "RR portal alert", "NOT_ASSIGNED", "Not assigned");
    /** EXC-011: types that can be acknowledged (EXPIRING only while amber). */
    static final Set<String> ACKABLE = Set.of("EXPIRING", "LAPSED", "DWELL", "RR_ALERT", "NOT_ASSIGNED");
    static final Duration STALE_AFTER = Duration.ofHours(48);

    private final JdbcClient db;
    private final BookingRepo bookings;
    private final EwbService ewbs;
    private final ExtensionService extensions;
    private final RailService rail;
    private final LocationService locations;
    private final BookingBlocks blocks;
    private final TenantService tenants;
    private final AuditService audit;
    private final AppClock clock;

    public ExceptionService(JdbcClient db, BookingRepo bookings, EwbService ewbs, ExtensionService extensions,
                            RailService rail, LocationService locations, BookingBlocks blocks, TenantService tenants,
                            AuditService audit, AppClock clock) {
        this.db = db;
        this.bookings = bookings;
        this.ewbs = ewbs;
        this.extensions = extensions;
        this.rail = rail;
        this.locations = locations;
        this.blocks = blocks;
        this.tenants = tenants;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * EXC-012. {@code action}: the fixing action (null when there is none); {@code ackable}: offers Acknowledge;
     * {@code bookingId} is null for Not assigned (no booking exists).
     */
    public record Exc(String key, String type, String title, String tone, String action, boolean ackable,
                      Long bookingId, String bookingNo, String containerNo, String ewbNo, String detail, Instant since,
                      String owner) {}

    /** EXC-001..EXC-007, EXC-016 for one booking (acknowledged ones included, owner not filled). */
    public List<Exc> forBooking(Booking b, int freeTimeHours) {
        List<Exc> out = new ArrayList<>();
        if (!b.stage().isOpen()) return out;
        Instant now = clock.instant();
        EwbService.Ewb e = ewbs.forBooking(b.id());
        RailService.Rake rake = b.rakeId() == null ? null : rail.rake(b.rakeId());

        // EXC-001 EWB gap
        EwbService.Expected x = EwbService.expected(b, rake == null ? null : rake.rrNo());
        EwbService.PartB last = ewbs.lastFiled(e.id());
        if (x.ref() != null && (last == null || !last.mode().equals(x.mode()) || !last.ref().equals(x.ref()))) {
            Instant since = switch (b.stage()) {
                case road1, terminal -> b.createdAt();
                case rail, arrived -> b.railLinkedAt();
                default -> b.gateOutAt();
            };
            String shows = last == null ? "no conveyance" : mode(last.mode()) + " · " + last.ref();
            out.add(exc("PARTB", "partb|" + b.id() + "|" + x.ref(), "r", "File Part B", false, b,
                    "EWB shows " + shows + ", container is on " + mode(x.mode()) + " · " + x.ref(), since));
        }

        // EXC-002..EXC-004 validity
        Instant exp = e.expiresAt();
        long cycle = exp.getEpochSecond();
        Instant opens = Validity.windowOpens(exp), closes = Validity.windowCloses(exp);
        boolean windowOpen = Validity.windowOpen(exp, now);
        if (!now.isBefore(closes)) {
            out.add(exc("LAPSED", "lapsed|" + b.id() + "|" + cycle, "r", null, true, b,
                    "Expired " + Ist.formatDateTime(exp) + "; the window closed " + Ist.formatDateTime(closes)
                            + " without an extension. The consignor must generate a new EWB.", closes));
        } else if (windowOpen && !e.autoExtend()) {
            out.add(exc("WINDOW_OFF", "windowoff|" + b.id() + "|" + cycle, "r", "Extend now", false, b,
                    "Expires " + Ist.formatDateTime(exp) + " · window closes " + Ist.formatDateTime(closes), opens));
        } else if (!now.isBefore(exp.minus(Duration.ofHours(24)))) {
            ExtensionService.Failure f = extensions.failure(e.id(), exp);
            boolean failed = f != null && extensions.failedForGood(e.id(), exp);
            String detail = failed ? "Extension failed: " + f.message()
                    : e.autoExtend() ? "Expires " + Ist.formatDateTime(exp) + " · auto-extend files from " + Ist.formatDateTime(opens)
                    : "Expires " + Ist.formatDateTime(exp) + " · auto-extend is off";
            out.add(exc("EXPIRING", "expiring|" + b.id() + "|" + cycle, failed ? "r" : "a",
                    failed ? "Retry extension" : null, !failed, b, detail, exp.minus(Duration.ofHours(24))));
        }

        // EXC-005 location stale: only while on a truck or on the train (terminal stays are covered by dwell)
        boolean onTruck = b.stage() == Stage.road1 || b.stage() == Stage.road2, onTrain = b.stage() == Stage.rail;
        List<LocationService.Event> evs = locations.events(b.id());
        Instant lastSeen = evs.isEmpty() ? b.createdAt() : evs.get(evs.size() - 1).eventAt();
        if (onTrain && b.railLinkedAt() != null && b.railLinkedAt().isAfter(lastSeen)) lastSeen = b.railLinkedAt();
        if ((onTruck || onTrain) && Duration.between(lastSeen, now).compareTo(STALE_AFTER) > 0) {
            String place = evs.isEmpty() ? b.consignorCity() : evs.get(evs.size() - 1).place();
            out.add(exc("STALE", "stale|" + b.id() + "|" + lastSeen.getEpochSecond(), "a",
                    onTrain ? "Add station event" : "Add location", false, b,
                    "No location for " + Duration.between(lastSeen, now).toHours() + "h · last at " + place + " "
                            + Ist.formatDateTime(lastSeen), lastSeen.plus(STALE_AFTER)));
        }

        // EXC-006 dwell (warning only)
        Instant dwellStart = b.stage() == Stage.terminal ? b.gateInAt() : b.stage() == Stage.arrived ? b.arrivedAt() : null;
        if (dwellStart != null && Duration.between(dwellStart, now).toMinutes() > freeTimeHours * 60L) {
            long h = Duration.between(dwellStart, now).toHours();
            String at = b.stage() == Stage.terminal ? b.originTerminal() : b.destTerminal();
            out.add(exc("DWELL", "dwell|" + b.id() + "|" + b.stage().name(), "a", null, true, b,
                    h + "h at " + at + " · free time " + freeTimeHours + "h", dwellStart.plus(Duration.ofHours(freeTimeHours))));
        }

        // EXC-007 RR portal alert on the latest rail filing
        ewbs.partB(e.id()).stream().filter(p -> "RAIL".equals(p.mode()) && "FILED".equals(p.status()))
                .reduce((a, c) -> c)
                .filter(p -> p.portalAlertCode() != null)
                .ifPresent(p -> out.add(exc("RR_ALERT", "rralert|" + b.id() + "|" + p.id(), "r", "Correct RR", true, b,
                        "Portal " + p.portalAlertCode() + ": " + p.portalAlertMsg(), p.portalAlertAt())));
        return out;
    }

    /** ROAD → Road, as the UI writes it. */
    static String mode(String m) { return m.charAt(0) + m.substring(1).toLowerCase(Locale.ROOT); }

    private static Exc exc(String type, String key, String tone, String action, boolean ackable, Booking b, String detail,
                           Instant since) {
        return new Exc(key, type, TITLE.get(type), tone, action, ackable, b.id(), b.bookingNo(), b.containerNo(),
                b.ewbNo(), detail, since, null);
    }

    /** EXC-008: blocked booking attempts without a booking yet. */
    List<Exc> notAssigned(long tenantId) {
        String gstin = tenants.tenant(tenantId).gstin();
        return blocks.open(tenantId).stream().map(k -> new Exc("notassigned|" + k.ewbNo(), "NOT_ASSIGNED",
                TITLE.get("NOT_ASSIGNED"), "a", null, true, null, null, null, k.ewbNo(),
                "EWB names " + k.transporterName() + " (" + k.transporterGstin() + "). Ask " + k.consignorName()
                        + " to assign GSTIN " + gstin + " · " + k.attempts() + (k.attempts() == 1 ? " attempt" : " attempts"),
                k.firstAt(), null)).toList();
    }

    /** EXC-010..EXC-016: open exceptions of a tenant, acknowledged ones hidden, owners filled, in list order. */
    public List<Exc> list(long tenantId, String type) {
        int free = tenants.settings(tenantId).freeTimeHours();
        Set<String> acked = new HashSet<>(db.sql("select exc_key from exception_ack where tenant_id = ?").param(tenantId)
                .query(String.class).list());
        Map<String, String> owners = new HashMap<>();
        db.sql("select exc_key, owner from exception_owner where tenant_id = ?").param(tenantId)
                .query((rs, n) -> owners.put(rs.getString(1), rs.getString(2))).list();
        List<Exc> all = new ArrayList<>();
        for (Booking b : bookings.open(tenantId)) all.addAll(forBooking(b, free));
        all.addAll(notAssigned(tenantId));
        List<Exc> out = new ArrayList<>();
        for (Exc x : all)
            if (!acked.contains(x.key()) && (type == null || type.isBlank() || x.type().equalsIgnoreCase(type)))
                out.add(owners.containsKey(x.key()) ? withOwner(x, owners.get(x.key())) : x);
        out.sort(Comparator.comparingInt((Exc x) -> ORDER.indexOf(x.type()))
                .thenComparing(x -> "r".equals(x.tone()) ? 0 : 1)
                .thenComparing(Exc::since, Comparator.nullsLast(Comparator.naturalOrder())));
        return out;
    }

    private static Exc withOwner(Exc x, String owner) {
        return new Exc(x.key(), x.type(), x.title(), x.tone(), x.action(), x.ackable(), x.bookingId(), x.bookingNo(),
                x.containerNo(), x.ewbNo(), x.detail(), x.since(), owner);
    }

    private Map<String, Exc> current(long tenantId) {
        Map<String, Exc> m = new HashMap<>();
        for (Exc x : list(tenantId, null)) m.put(x.key(), x);
        return m;
    }

    /** EXC-011, EXC-015: acknowledge one or many items; only current, acknowledgeable items of this tenant. */
    @Transactional
    public int acknowledge(long tenantId, List<String> keys, String actor) {
        if (keys == null || keys.isEmpty()) throw ApiException.invalid("NO_KEYS", "Choose at least one item.");
        Map<String, Exc> cur = current(tenantId);
        for (String k : keys) {
            Exc x = cur.get(k);
            if (x == null) throw ApiException.notFound("Exception");
            if (!x.ackable())
                throw ApiException.invalid("NOT_ACKNOWLEDGEABLE", x.title() + " cannot be acknowledged; fix it instead.");
        }
        int n = 0;
        for (String k : keys) {
            Exc x = cur.get(k);
            n += db.sql("insert into exception_ack(tenant_id, exc_key, acked_by, acked_at) values (?,?,?,?) on conflict do nothing")
                    .params(tenantId, k, actor, Db.ts(clock.instant())).update();
            audit.log(tenantId, actor, "Exception acknowledged", x.bookingId(), x.title() + " · " + k, "Acknowledged");
        }
        return n;
    }

    /** EXC-013: the user takes an item; they become its owner. */
    @Transactional
    public Exc take(long tenantId, String key, String actor) {
        Exc x = current(tenantId).get(key);
        if (x == null) throw ApiException.notFound("Exception");
        db.sql("""
                insert into exception_owner(tenant_id, exc_key, owner, taken_at) values (?,?,?,?)
                on conflict (tenant_id, exc_key) do update set owner = excluded.owner, taken_at = excluded.taken_at""")
                .params(tenantId, key, actor, Db.ts(clock.instant())).update();
        audit.log(tenantId, actor, "Exception taken", x.bookingId(), x.title() + " · " + key, "Owner " + actor);
        return withOwner(x, actor);
    }
}
