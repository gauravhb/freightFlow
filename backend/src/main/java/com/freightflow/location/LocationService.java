package com.freightflow.location;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.common.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/** Location events and the daily 21:00 IST snapshot (docs/specs/location-history.md). */
@Service
public class LocationService {
    /** LOC-002: higher wins. */
    public static final Map<String, Integer> PRECEDENCE = Map.of("TERMINAL", 3, "RAIL", 2, "OPS", 1);
    public static final Map<String, String> SOURCE_LABEL = Map.of("TERMINAL", "Terminal", "RAIL", "Rail feed", "OPS", "Ops");
    static final int SNAPSHOT_HOUR = 21;

    private final JdbcClient db;
    private final BookingRepo bookings;
    private final AppClock clock;
    private final AuditService audit;
    private final com.freightflow.ewb.EwbService ewbs;

    public LocationService(JdbcClient db, BookingRepo bookings, AppClock clock, AuditService audit,
                           com.freightflow.ewb.EwbService ewbs) {
        this.ewbs = ewbs;
        this.db = db;
        this.bookings = bookings;
        this.clock = clock;
        this.audit = audit;
    }

    public record Event(long id, String place, String state, String pin, String source, Instant eventAt, String note,
                        String createdBy) {}

    public record Snapshot(LocalDate day, String place, String source, Instant eventAt, String note) {}

    private static Event mapEvent(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Event(rs.getLong("id"), rs.getString("place"), rs.getString("state"), rs.getString("pin"),
                rs.getString("source"), Db.instant(rs, "event_at"), rs.getString("note"), rs.getString("created_by"));
    }

    /** LOC-001: state and PIN come from the place catalog (terminals, stations); blank when unknown. */
    @Transactional
    public void add(long tenantId, long bookingId, String place, String source, Instant at, String note, String actor) {
        Places.Place p = Places.find(place).orElse(null);
        add(tenantId, bookingId, place, p == null ? "" : p.state(), p == null ? "" : p.pin(), source, at, note, actor);
    }

    @Transactional
    public void add(long tenantId, long bookingId, String place, String state, String pin, String source, Instant at,
                    String note, String actor) {
        db.sql("""
                insert into location_event(tenant_id, booking_id, place, state, pin, source, event_at, note, created_by, created_at)
                values (?,?,?,?,?,?,?,?,?,?)""")
                .params(tenantId, bookingId, place, state == null ? "" : state, pin == null ? "" : pin, source, Db.ts(at),
                        note == null ? "" : note, actor, Db.ts(clock.instant()))
                .update();
    }

    /** LOC-008: manual entry by ops; state and 6-digit PIN required (LOC-001). */
    @Transactional
    public void addManual(long tenantId, long bookingId, String place, String state, String pin, Instant at, String note,
                          String actor) {
        Booking b = bookings.get(tenantId, bookingId);
        if (!b.stage().isOpen()) throw ApiException.conflict("BOOKING_CLOSED", "This booking is delivered.");
        if (place == null || place.isBlank()) throw ApiException.invalid("PLACE_REQUIRED", "Enter the place.");
        if (state == null || !Places.STATES.contains(state.trim()))
            throw ApiException.invalid("STATE_REQUIRED", "Choose the state.");
        if (pin == null || !pin.trim().matches("[1-9]\\d{5}"))
            throw ApiException.invalid("BAD_PIN", "Enter the 6-digit PIN code.");
        Instant when = at == null ? clock.instant() : at;
        if (when.isAfter(clock.instant())) throw ApiException.invalid("FUTURE_TIME", "The time cannot be in the future.");
        if (when.isBefore(b.createdAt())) throw ApiException.invalid("BEFORE_BOOKING", "The time is before the booking was made.");
        add(tenantId, bookingId, place.trim(), state.trim(), pin.trim(), "OPS", when, note, actor);
        audit.log(tenantId, actor, "Location added", bookingId, place.trim(), "Saved");
    }

    public List<Event> events(long bookingId) {
        return db.sql("select * from location_event where booking_id = ? order by event_at, id").param(bookingId)
                .query(LocationService::mapEvent).list();
    }

    /** The container's current place: latest event, else the consignor's city. */
    public String currentPlace(Booking b) {
        return db.sql("select place from location_event where booking_id = ? order by event_at desc, id desc limit 1")
                .param(b.id()).query(String.class).optional().orElse(b.consignorCity());
    }

    /** Where the container is, with state and PIN for the extension request (EXT-012). */
    public record PlaceNow(String place, String state, String pin, String note) {}

    /**
     * EXT-012: latest place; if it has no state/PIN, the latest earlier place that has them is used (and said so);
     * failing that, the consignor's address from the EWB.
     */
    public PlaceNow currentForExtension(Booking b) {
        List<Event> evs = events(b.id());
        Event latest = evs.isEmpty() ? null : evs.get(evs.size() - 1);
        if (latest != null && pinOk(latest.pin())) return new PlaceNow(latest.place(), latest.state(), latest.pin(), null);
        for (int i = evs.size() - 2; i >= 0; i--) {
            Event e = evs.get(i);
            if (pinOk(e.pin()))
                return new PlaceNow(e.place(), e.state(), e.pin(), "No PIN for " + (latest == null ? "current place" : latest.place())
                        + "; used " + e.place());
        }
        return new PlaceNow(latest != null ? latest.place() : b.consignorCity(), b.consignorState(), b.consignorPin(),
                "No PIN for current place; used the consignor's address");
    }

    private static boolean pinOk(String pin) { return pin != null && pin.matches("\\d{6}"); }

    public List<Snapshot> snapshots(long bookingId) {
        return db.sql("select * from location_snapshot where booking_id = ? order by day desc").param(bookingId)
                .query((rs, n) -> new Snapshot(rs.getDate("day").toLocalDate(), rs.getString("place"), rs.getString("source"),
                        Db.instant(rs, "event_at"), rs.getString("note")))
                .list();
    }

    // ---------- snapshot job (LOC-003..LOC-006) ----------

    /** The latest IST day whose 21:00 snapshot time has passed. */
    LocalDate lastDueDay(Instant now) {
        LocalDate today = Ist.date(now);
        return now.isBefore(Ist.at(today, SNAPSHOT_HOUR, 0)) ? today.minusDays(1) : today;
    }

    /**
     * Commits every due, uncommitted day for every booking (catch-up included). Idempotent:
     * (booking, day) is unique and existing rows are never changed. Returns rows written.
     */
    @Transactional
    public int runSnapshot() {
        Instant now = clock.instant();
        LocalDate due = lastDueDay(now);
        int written = 0;
        for (Booking b : bookings.activeSince(Ist.at(due.minusDays(60), 0, 0))) {
            LocalDate first = Ist.date(b.createdAt());
            LocalDate last = b.deliveredAt() != null && Ist.date(b.deliveredAt()).isBefore(due) ? Ist.date(b.deliveredAt()) : due;
            if (last.isBefore(first)) continue;
            LocalDate committed = db.sql("select max(day) as d from location_snapshot where booking_id = ?").param(b.id())
                    .query((rs, n) -> Optional.ofNullable(rs.getDate("d")).map(java.sql.Date::toLocalDate)).single().orElse(null);
            LocalDate from = committed == null ? first : committed.plusDays(1);
            if (from.isAfter(last)) continue;
            List<Event> evs = events(b.id());
            String prevPlace = committed == null ? b.consignorCity()
                    : db.sql("select place from location_snapshot where booking_id = ? and day = ?").params(b.id(), committed)
                    .query(String.class).single();
            for (LocalDate d = from; !d.isAfter(last); d = d.plusDays(1)) {
                Instant dayStart = Ist.at(d, 0, 0), dayEnd = Ist.at(d.plusDays(1), 0, 0);
                Event best = evs.stream()
                        .filter(e -> !e.eventAt().isBefore(dayStart) && e.eventAt().isBefore(dayEnd))
                        .max(Comparator.comparingInt((Event e) -> PRECEDENCE.get(e.source())).thenComparing(Event::eventAt))
                        .orElse(null);
                String place = best != null ? best.place() : prevPlace;
                String source = best != null ? best.source() : "NONE";
                String note = best != null ? best.note() : "No movement recorded";
                written += db.sql("""
                        insert into location_snapshot(tenant_id, booking_id, day, place, source, event_at, note, committed_at)
                        values (?,?,?,?,?,?,?,?) on conflict (booking_id, day) do nothing""")
                        .params(b.tenantId(), b.id(), d, place, source, best == null ? null : Db.ts(best.eventAt()), note,
                                Db.ts(now)).update();
                prevPlace = place;
            }
        }
        return written;
    }

    // ---------- history view (LOC-007, LOC-006) ----------

    /** {@code ewbPlace}: what the EWB showed by the end of that day (LOC-009). */
    public record Row(String day, String place, String source, String time, String note, boolean committed,
                      String correction, String ewbPlace) {}

    public List<Row> history(long tenantId, long bookingId) {
        Booking b = bookings.get(tenantId, bookingId);
        List<Event> evs = events(b.id());
        List<Row> rows = new ArrayList<>();
        List<Snapshot> snaps = snapshots(b.id());
        List<com.freightflow.ewb.EwbService.FiledPlace> filed = ewbs.filedPlaces(b.id());
        LocalDate lastCommitted = snaps.isEmpty() ? null : snaps.get(0).day();
        // Today's (or any uncommitted day's) latest event first, marked not yet committed.
        evs.stream().filter(e -> lastCommitted == null || Ist.date(e.eventAt()).isAfter(lastCommitted))
                .max(Comparator.comparing(Event::eventAt))
                .ifPresent(e -> rows.add(new Row(Ist.formatDate(e.eventAt()), e.place(), label(e.source()),
                        Ist.formatDateTime(e.eventAt()), e.note(), false, null, ewbPlaceBy(filed, clock.instant()))));
        for (Snapshot s : snaps) {
            Instant ds = Ist.at(s.day(), 0, 0), de = Ist.at(s.day().plusDays(1), 0, 0);
            int committedRank = PRECEDENCE.getOrDefault(s.source(), 0);
            String correction = evs.stream()
                    .filter(e -> !e.eventAt().isBefore(ds) && e.eventAt().isBefore(de))
                    .filter(e -> PRECEDENCE.get(e.source()) > committedRank && !e.place().equals(s.place()))
                    .max(Comparator.comparingInt((Event e) -> PRECEDENCE.get(e.source())).thenComparing(Event::eventAt))
                    .map(e -> "Late " + label(e.source()).toLowerCase() + " report: " + e.place() + " at "
                            + Ist.formatDateTime(e.eventAt()))
                    .orElse(null);
            rows.add(new Row(Ist.formatDate(Ist.at(s.day(), 12, 0)), s.place(), label(s.source()),
                    s.eventAt() == null ? "" : Ist.formatDateTime(s.eventAt()), s.note(), true, correction,
                    ewbPlaceBy(filed, de)));
        }
        return rows;
    }

    /** LOC-009: from-place of the latest Part B / extension filed before {@code until}. */
    static String ewbPlaceBy(List<com.freightflow.ewb.EwbService.FiledPlace> filed, Instant until) {
        String place = null;
        for (var f : filed) if (f.at() != null && f.at().isBefore(until)) place = f.place();
        return place;
    }

    static String label(String source) { return SOURCE_LABEL.getOrDefault(source, "No movement"); }
}
