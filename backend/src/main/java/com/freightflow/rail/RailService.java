package com.freightflow.rail;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.booking.BookingService;
import com.freightflow.booking.Stage;
import com.freightflow.common.*;
import com.freightflow.ewb.EwbService;
import com.freightflow.location.LocationService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** RR/FNR linking, rake status and the Rail tracker (docs/specs/rail-tracker.md). */
@Service
public class RailService {
    private final JdbcClient db;
    private final BookingRepo bookings;
    private final BookingService bookingService;
    private final EwbService ewbs;
    private final LocationService locations;
    private final RailStatusClient feed;
    private final AuditService audit;
    private final AppClock clock;

    public RailService(JdbcClient db, BookingRepo bookings, BookingService bookingService, EwbService ewbs,
                       LocationService locations, RailStatusClient feed, AuditService audit, AppClock clock) {
        this.db = db;
        this.bookings = bookings;
        this.bookingService = bookingService;
        this.ewbs = ewbs;
        this.locations = locations;
        this.feed = feed;
        this.audit = audit;
        this.clock = clock;
    }

    public record Rake(long id, long tenantId, String rrNo, String fnr, String fromStation, String toStation,
                       Instant departedAt, Instant eta, String status, String lastStation, Instant lastEventAt,
                       Instant arrivedAt, Instant createdAt) {}

    public record Event(String station, String type, Instant at) {}

    private static Rake map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Rake(rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("rr_no"), rs.getString("fnr"),
                rs.getString("from_station"), rs.getString("to_station"), Db.instant(rs, "departed_at"),
                Db.instant(rs, "eta"), rs.getString("status"), rs.getString("last_station"),
                Db.instant(rs, "last_event_at"), Db.instant(rs, "arrived_at"), Db.instant(rs, "created_at"));
    }

    public Rake rake(long id) {
        return db.sql("select * from rake where id = ?").param(id).query(RailService::map).single();
    }

    public List<Event> events(long rakeId) {
        return db.sql("select * from rake_event where rake_id = ? order by event_at, id").param(rakeId)
                .query((rs, n) -> new Event(rs.getString("station"), rs.getString("event_type"), Db.instant(rs, "event_at")))
                .list();
    }

    /** RAIL-001..RAIL-004, RAIL-011. */
    @Transactional
    public Booking link(long tenantId, long bookingId, String rrNo, String fnr, String actor) {
        String rr = rrNo == null ? "" : rrNo.replaceAll("\\s", "");
        String f = fnr == null ? "" : fnr.replaceAll("\\s", "");
        if (!rr.matches("\\d{9}")) throw ApiException.invalid("INVALID_RR", "RR number must be 9 digits.");
        if (!f.matches("\\d{11}")) throw ApiException.invalid("INVALID_FNR", "FNR must be 11 digits.");
        Booking b = bookings.lock(tenantId, bookingId);
        if (b.stage() == Stage.road1) b = bookingService.gateIn(tenantId, bookingId, actor);
        if (b.stage() != Stage.terminal && b.stage() != Stage.rail)
            throw ApiException.conflict("RAIL_STAGE", "RR and FNR can be linked while the container is at the origin terminal or on rail.");
        Rake existing = db.sql("select * from rake where tenant_id = ? and rr_no = ?").params(tenantId, rr)
                .query(RailService::map).optional().orElse(null);
        if (existing != null && !existing.fnr().equals(f))
            throw ApiException.conflict("RR_FNR_MISMATCH", "RR " + rr + " is already linked with FNR " + existing.fnr() + ".");
        if (existing != null && (!existing.fromStation().equals(b.originTerminal()) || !existing.toStation().equals(b.destTerminal())))
            throw ApiException.conflict("RAKE_ROUTE", "RR " + rr + " is for " + existing.fromStation() + " → " + existing.toStation() + ".");
        if (b.rakeId() != null && existing != null && b.rakeId() == existing.id()) return b;
        Instant now = clock.instant();
        long rakeId = existing != null ? existing.id() : db.sql("""
                insert into rake(tenant_id, rr_no, fnr, from_station, to_station, created_at) values (?,?,?,?,?,?) returning id""")
                .params(tenantId, rr, f, b.originTerminal(), b.destTerminal(), Db.ts(now)).query(Long.class).single();
        boolean correction = b.rakeId() != null;
        bookingService.markOnRail(b, rakeId);
        Booking nb = bookings.get(tenantId, bookingId);
        locations.add(tenantId, bookingId, b.originTerminal(), "OPS", now, "RR " + rr + " · FNR " + f + " linked", actor);
        audit.log(tenantId, actor, correction ? "RR/FNR corrected" : "RR/FNR linked", bookingId, "RR " + rr + " FNR " + f, "Success");
        ewbs.file(nb, "rail", rr, b.originTerminal(), actor);
        poll(rakeId);
        return bookings.get(tenantId, bookingId);
    }

    /** RAIL-005..RAIL-007: fetch the feed, store new events (never overwrite newer data), move arrivals. */
    @Transactional
    public void poll(long rakeId) {
        Rake r = rake(rakeId);
        List<Booking> onRake = bookings.onRake(rakeId);
        int railKm = onRake.isEmpty() ? 500 : onRake.get(0).railKm();
        RailStatusClient.Status s = feed.status(new RailStatusClient.Query(r.rrNo(), r.fnr(), r.fromStation(),
                r.toStation(), r.createdAt(), railKm));
        Instant now = clock.instant();
        for (RailStatusClient.RakeEvent e : s.events()) {
            int inserted = db.sql("""
                    insert into rake_event(tenant_id, rake_id, station, event_type, event_at, received_at)
                    values (?,?,?,?,?,?) on conflict do nothing""")
                    .params(r.tenantId(), rakeId, e.station(), e.type(), Db.ts(e.at()), Db.ts(now)).update();
            if (inserted == 0) continue;
            for (Booking b : onRake)
                if (b.stage() == Stage.rail)
                    locations.add(b.tenantId(), b.id(), e.station(), "RAIL", e.at(), e.type() + " · FNR " + r.fnr(), "Rail feed");
        }
        Event latest = db.sql("select * from rake_event where rake_id = ? order by event_at desc, id desc limit 1").param(rakeId)
                .query((rs, n) -> new Event(rs.getString("station"), rs.getString("event_type"), Db.instant(rs, "event_at")))
                .optional().orElse(null);
        Event arrived = events(rakeId).stream().filter(e -> "Arrived".equals(e.type())).findFirst().orElse(null);
        db.sql("update rake set departed_at=?, eta=?, last_station=?, last_event_at=?, status=?, arrived_at=? where id=?")
                .params(Db.ts(s.departedAt()), Db.ts(s.eta()), latest == null ? null : latest.station(),
                        latest == null ? null : Db.ts(latest.at()), arrived != null ? "ARRIVED" : "RUNNING",
                        arrived == null ? null : Db.ts(arrived.at()), rakeId)
                .update();
        if (arrived != null) {
            for (Booking b : onRake) {
                if (b.stage() != Stage.rail) continue;
                bookingService.markArrived(b, arrived.at());
                locations.add(b.tenantId(), b.id(), r.toStation(), "TERMINAL", arrived.at(), "Arrived at terminal", "Rail feed");
                audit.log(b.tenantId(), "Rail feed", "Rake arrived", b.id(), r.toStation(), "FNR " + r.fnr());
            }
        }
    }

    /** Job: poll every running rake (all tenants). */
    public int pollRunning() {
        List<Long> ids = db.sql("select id from rake where status = 'RUNNING' order by id").query(Long.class).list();
        ids.forEach(this::poll);
        return ids.size();
    }

    // ---------- views ----------

    public record TrackerRow(long bookingId, String containerNo, String ewbNo, String invoiceNo, String rrNo, String fnr,
                             String fromStation, String toStation, String lastStation, Instant lastEventAt, Instant eta,
                             String status) {}

    /** RAIL-008, RAIL-009. */
    public List<TrackerRow> tracker(long tenantId, String status, String q) {
        List<TrackerRow> rows = db.sql("""
                select b.id, b.container_no, b.ewb_no, b.invoice_no, b.stage, r.rr_no, r.fnr, r.from_station, r.to_station,
                       r.last_station, r.last_event_at, r.eta, r.status
                from booking b join rake r on r.id = b.rake_id
                where b.tenant_id = ? and b.stage in ('rail', 'arrived')""")
                .param(tenantId)
                .query((rs, n) -> {
                    boolean arr = "arrived".equals(rs.getString("stage")) || "ARRIVED".equals(rs.getString("status"));
                    return new TrackerRow(rs.getLong("id"), rs.getString("container_no"), rs.getString("ewb_no"),
                            rs.getString("invoice_no"), rs.getString("rr_no"), rs.getString("fnr"),
                            rs.getString("from_station"), rs.getString("to_station"), rs.getString("last_station"),
                            Db.instant(rs, "last_event_at"), arr ? null : Db.instant(rs, "eta"), arr ? "Arrived" : "Running");
                }).list();
        String needle = q == null ? "" : q.replaceAll("\\s", "").toLowerCase(Locale.ROOT);
        List<TrackerRow> out = new ArrayList<>();
        for (TrackerRow r : rows) {
            if ("running".equalsIgnoreCase(status) && !"Running".equals(r.status())) continue;
            if ("arrived".equalsIgnoreCase(status) && !"Arrived".equals(r.status())) continue;
            if (!needle.isEmpty() && !(r.containerNo() + r.ewbNo() + r.invoiceNo() + r.rrNo() + r.fnr())
                    .replaceAll("\\s", "").toLowerCase(Locale.ROOT).contains(needle)) continue;
            out.add(r);
        }
        out.sort((a, b) -> {
            Instant x = a.eta() != null ? a.eta() : a.lastEventAt(), y = b.eta() != null ? b.eta() : b.lastEventAt();
            if (a.eta() == null && b.eta() != null) return 1;
            if (a.eta() != null && b.eta() == null) return -1;
            return x == null || y == null ? 0 : x.compareTo(y);
        });
        return out;
    }
}
