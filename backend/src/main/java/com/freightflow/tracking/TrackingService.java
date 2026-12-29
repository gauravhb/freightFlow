package com.freightflow.tracking;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.booking.Stage;
import com.freightflow.common.ApiException;
import com.freightflow.common.AppClock;
import com.freightflow.common.Ist;
import com.freightflow.ewb.EwbService;
import com.freightflow.location.LocationService;
import com.freightflow.lr.LrService;
import com.freightflow.rail.RailService;
import com.freightflow.tenancy.TenantService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Public tracking page data (docs/specs/public-tracking.md). Builds a separate DTO that only
 * holds allowed fields: no prices, GSTINs, invoice values, contacts, drivers or FNR (TRK-003).
 */
@Service
public class TrackingService {
    private final BookingRepo bookings;
    private final TenantService tenants;
    private final LrService lrs;
    private final EwbService ewbs;
    private final RailService rail;
    private final LocationService locations;
    private final AppClock clock;

    public TrackingService(BookingRepo bookings, TenantService tenants, LrService lrs, EwbService ewbs, RailService rail,
                           LocationService locations, AppClock clock) {
        this.bookings = bookings;
        this.tenants = tenants;
        this.lrs = lrs;
        this.ewbs = ewbs;
        this.rail = rail;
        this.locations = locations;
        this.clock = clock;
    }

    /** Newest first; events at the same instant in the order they were recorded (latest first). */
    static final Comparator<LocationService.Event> NEWEST_FIRST =
            Comparator.comparing(LocationService.Event::eventAt).thenComparingLong(LocationService.Event::id).reversed();

    public record Step(String name, String state) {}

    public record Update(String time, String text, String place) {}

    public record PublicView(String tenantName, String lrNo, String headline, String lastSeen, List<Step> steps,
                             String containerNo, String fromCity, String toCity, String deliveryLabel, String deliveryDate,
                             String ewbValidUntil, List<Update> updates) {}

    public PublicView track(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{16,64}")) throw notFound();
        Booking b = bookings.byToken(token).orElseThrow(TrackingService::notFound);
        TenantService.Tenant t = tenants.tenant(b.tenantId());
        Instant now = clock.instant();
        RailService.Rake rake = b.rakeId() == null ? null : rail.rake(b.rakeId());
        String headline = switch (b.stage()) {
            case road1 -> "On the road to " + b.originTerminal();
            case terminal -> "At " + b.originTerminal() + ", waiting for the train";
            case rail -> "On the train";
            case arrived -> "At " + b.destTerminal() + ", waiting for the last-mile truck";
            case road2 -> "Out for delivery";
            case delivered -> "Delivered";
        };
        String lastSeen = b.stage() == Stage.rail && rake != null && rake.lastStation() != null
                ? "Last seen at " + rake.lastStation() + " · " + Ist.formatDateTime(rake.lastEventAt()) : null;
        int idx = b.stage().ordinal();
        int[][] stepStages = {{0}, {1}, {2, 3}, {4}};
        String[] names = {"First mile", "Terminal", "Rail", "Last mile"};
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            int[] s = stepStages[i];
            String state = idx > s[s.length - 1] ? "done" : (idx >= s[0] ? "current" : "next");
            steps.add(new Step(names[i], state));
        }
        Instant eta = switch (b.stage()) {
            case road1 -> now.plus(hours(b.firstMileKm() / 30.0 + 30));
            case terminal -> now.plus(hours(b.railKm() / 30.0 + b.lastMileKm() / 30.0 + 36));
            case rail -> (rake != null && rake.eta() != null && rake.eta().isAfter(now) ? rake.eta() : now).plus(Duration.ofHours(18));
            case arrived -> now.plus(Duration.ofHours(14));
            case road2 -> now.plus(hours(b.lastMileKm() / 30.0 + 2));
            case delivered -> b.deliveredAt();
        };
        EwbService.Ewb e = ewbs.forBooking(b.id());
        List<Update> updates = locations.events(b.id()).stream()
                .sorted(NEWEST_FIRST)
                .limit(6)
                .map(ev -> new Update(Ist.formatDateTime(ev.eventAt()), publicText(ev), ev.place()))
                .toList();
        return new PublicView(t.name(), lrs.forBooking(b.id()).lrNo(), headline, lastSeen, steps, b.containerNo(),
                b.consignorCity(), b.consigneeCity(), b.stage() == Stage.delivered ? "Delivered on" : "Expected delivery",
                Ist.formatDate(eta), b.stage().isOpen() ? Ist.formatDateTime(e.expiresAt()) : "Closed", updates);
    }

    /** TRK-010: one road leg on the LR page. */
    public record RoadLeg(String name, String from, String to, String status, String time) {}

    public record LrView(String tenantName, String lrNo, String version, String containerNo, String fromCity,
                         String toCity, List<RoadLeg> legs, String ewbValidUntil, List<Update> updates) {}

    /**
     * TRK-010: the LR page shows only this LR's road legs: no rail data (RR, FNR, train, stations, rail ETA), no truck
     * numbers, prices, GSTINs, names or mobiles.
     */
    public LrView trackLr(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{16,64}")) throw notFound();
        LrService.Lr lr = lrs.byToken(token).orElseThrow(TrackingService::notFound);
        Booking b = bookings.byId(lr.bookingId()).orElseThrow(TrackingService::notFound);
        TenantService.Tenant t = tenants.tenant(b.tenantId());
        int i = b.stage().ordinal();
        RoadLeg first = new RoadLeg("First mile", b.consignorCity(), b.originTerminal(),
                i == 0 ? "On the road" : "At terminal",
                Ist.formatDateTime(i == 0 ? b.createdAt() : b.gateInAt() != null ? b.gateInAt() : b.railLinkedAt()));
        RoadLeg last = new RoadLeg("Last mile", b.destTerminal(), b.consigneeCity(),
                b.stage() == Stage.delivered ? "Delivered" : b.stage() == Stage.road2 ? "On the road" : "Not started",
                b.stage() == Stage.delivered ? Ist.formatDateTime(b.deliveredAt())
                        : b.stage() == Stage.road2 ? Ist.formatDateTime(b.gateOutAt()) : null);
        EwbService.Ewb e = ewbs.forBooking(b.id());
        List<Update> updates = locations.events(b.id()).stream()
                .filter(TrackingService::isRoadEvent)
                .sorted(NEWEST_FIRST)
                .limit(6)
                .map(ev -> new Update(Ist.formatDateTime(ev.eventAt()), publicText(ev), ev.place()))
                .toList();
        return new LrView(t.name(), lr.lrNo(), lr.currentVersion(), b.containerNo(), b.consignorCity(), b.consigneeCity(),
                List.of(first, last), b.stage().isOpen() ? Ist.formatDateTime(e.expiresAt()) : "Closed", updates);
    }

    /** Road events only: terminal gates, truck at consignor, delivery, manual road locations; never rail. */
    static boolean isRoadEvent(LocationService.Event ev) {
        if ("RAIL".equals(ev.source())) return false;
        String note = ev.note() == null ? "" : ev.note();
        return !note.startsWith("RR ");
    }

    /** Strip identifiers the public must not see (FNR, RR, truck/driver details). */
    static String publicText(LocationService.Event ev) {
        String note = ev.note() == null ? "" : ev.note();
        if ("RAIL".equals(ev.source()))
            return note.startsWith("RR issued") ? "Loaded on train" : note.replaceAll(" · FNR \\d+", "");
        if ("OPS".equals(ev.source()) && !note.startsWith("RR ") && !note.startsWith("Truck ") && !note.startsWith("Delivered"))
            return "Location update"; // free-text ops notes are never published
        if (note.startsWith("RR ")) return "Booked on train";
        if (note.startsWith("Truck ")) return "Truck at consignor";
        if (note.startsWith("Gate-out")) return "Left terminal on last-mile truck";
        if (note.startsWith("Delivered")) return "Delivered";
        return note.replaceAll(" · FNR \\d+", "");
    }

    private static Duration hours(double h) { return Duration.ofMinutes(Math.round(h * 60)); }

    private static ApiException notFound() {
        return new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "NOT_FOUND", "Tracking link not found.");
    }
}
