package com.freightflow.exception;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.booking.Stage;
import com.freightflow.common.*;
import com.freightflow.ewb.EwbService;
import com.freightflow.extension.ExtensionService;
import com.freightflow.rail.RailService;
import com.freightflow.tenancy.TenantService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** The three exception types, computed from current state (docs/specs/exceptions.md). */
@Service
public class ExceptionService {
    public static final List<String> ORDER = List.of("PARTB", "EXTFAIL", "DWELL");
    static final Map<String, String> TITLE = Map.of("PARTB", "Part B not updated", "EXTFAIL", "Auto-extension failed",
            "DWELL", "Over free time");
    static final Map<String, String> TONE = Map.of("PARTB", "r", "EXTFAIL", "r", "DWELL", "a");
    static final Map<String, String> ACTION = Map.of("PARTB", "File Part B", "EXTFAIL", "Retry extension", "DWELL", "Acknowledge");

    private final JdbcClient db;
    private final BookingRepo bookings;
    private final EwbService ewbs;
    private final ExtensionService extensions;
    private final RailService rail;
    private final TenantService tenants;
    private final AuditService audit;
    private final AppClock clock;

    public ExceptionService(JdbcClient db, BookingRepo bookings, EwbService ewbs, ExtensionService extensions,
                            RailService rail, TenantService tenants, AuditService audit, AppClock clock) {
        this.db = db;
        this.bookings = bookings;
        this.ewbs = ewbs;
        this.extensions = extensions;
        this.rail = rail;
        this.tenants = tenants;
        this.audit = audit;
        this.clock = clock;
    }

    public record Exc(String key, String type, String title, String tone, String action, long bookingId,
                      String bookingNo, String containerNo, String detail, Instant since) {}

    /** EXC-001..EXC-003, EXC-009 for one booking (acknowledged ones included). */
    public List<Exc> forBooking(Booking b, int freeTimeHours) {
        List<Exc> out = new ArrayList<>();
        if (!b.stage().isOpen()) return out;
        Instant now = clock.instant();
        EwbService.Ewb e = ewbs.forBooking(b.id());

        String rr = b.rakeId() == null ? null : rail.rake(b.rakeId()).rrNo();
        EwbService.Expected x = EwbService.expected(b, rr);
        EwbService.PartB last = ewbs.lastFiled(e.id());
        if (x.ref() != null && (last == null || !last.mode().equals(x.mode()) || !last.ref().equals(x.ref()))) {
            Instant since = switch (b.stage()) {
                case road1, terminal -> b.createdAt();
                case rail, arrived -> b.railLinkedAt();
                default -> b.gateOutAt();
            };
            String shows = last == null ? "no conveyance" : mode(last.mode()) + " · " + last.ref();
            out.add(exc("PARTB", "partb|" + b.id() + "|" + x.ref(), b,
                    "EWB shows " + shows + ", container is on " + mode(x.mode()) + " · " + x.ref(), since));
        }

        ExtensionService.Failure f = extensions.failure(e.id(), e.expiresAt());
        if (f != null && extensions.failedForGood(e.id(), e.expiresAt()))
            out.add(exc("EXTFAIL", "extfail|" + b.id() + "|" + e.expiresAt().getEpochSecond(), b,
                    f.message() + " · expires " + Ist.formatDateTime(e.expiresAt()), f.firstAt()));

        Instant dwellStart = b.stage() == Stage.terminal ? b.gateInAt() : b.stage() == Stage.arrived ? b.arrivedAt() : null;
        if (dwellStart != null && Duration.between(dwellStart, now).toMinutes() > freeTimeHours * 60L) {
            long h = Duration.between(dwellStart, now).toHours();
            String at = b.stage() == Stage.terminal ? b.originTerminal() : b.destTerminal();
            out.add(exc("DWELL", "dwell|" + b.id() + "|" + b.stage().name(), b,
                    h + "h at " + at + " · free time " + freeTimeHours + "h", dwellStart.plus(Duration.ofHours(freeTimeHours))));
        }
        return out;
    }

    /** ROAD → Road, as the UI writes it. */
    static String mode(String m) { return m.charAt(0) + m.substring(1).toLowerCase(java.util.Locale.ROOT); }

    private static Exc exc(String type, String key, Booking b, String detail, Instant since) {
        return new Exc(key, type, TITLE.get(type), TONE.get(type), ACTION.get(type), b.id(), b.bookingNo(),
                b.containerNo(), detail, since);
    }

    /** EXC-004, EXC-005, EXC-007: open exceptions of a tenant, acknowledged ones hidden. */
    public List<Exc> list(long tenantId, String type) {
        int free = tenants.settings(tenantId).freeTimeHours();
        Set<String> acked = new HashSet<>(db.sql("select exc_key from exception_ack where tenant_id = ?").param(tenantId)
                .query(String.class).list());
        List<Exc> all = new ArrayList<>();
        for (Booking b : bookings.open(tenantId))
            for (Exc x : forBooking(b, free))
                if (!acked.contains(x.key()) && (type == null || type.isBlank() || x.type().equalsIgnoreCase(type)))
                    all.add(x);
        all.sort(Comparator.comparingInt((Exc x) -> ORDER.indexOf(x.type()))
                .thenComparing(Exc::since, Comparator.nullsLast(Comparator.naturalOrder())));
        return all;
    }

    /** EXC-005, EXC-008: acknowledge one or many Over free time items. */
    @Transactional
    public int acknowledge(long tenantId, List<String> keys, String actor) {
        if (keys == null || keys.isEmpty()) throw ApiException.invalid("NO_KEYS", "Choose at least one item.");
        int n = 0;
        for (String k : keys) {
            if (!k.startsWith("dwell|"))
                throw ApiException.invalid("NOT_ACKNOWLEDGEABLE", "Only Over free time can be acknowledged; fix the other items.");
            long bookingId = Long.parseLong(k.split("\\|")[1]);
            bookings.get(tenantId, bookingId); // 404 for another tenant's booking
            n += db.sql("insert into exception_ack(tenant_id, exc_key, acked_by, acked_at) values (?,?,?,?) on conflict do nothing")
                    .params(tenantId, k, actor, Db.ts(clock.instant())).update();
            audit.log(tenantId, actor, "Exception acknowledged", bookingId, k, "Acknowledged");
        }
        return n;
    }
}
