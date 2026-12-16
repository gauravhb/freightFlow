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
                .sorted(Comparator.comparing(LocationService.Event::eventAt).reversed())
                .limit(6)
                .map(ev -> new Update(Ist.formatDateTime(ev.eventAt()), publicText(ev), ev.place()))
                .toList();
        return new PublicView(t.name(), lrs.forBooking(b.id()).lrNo(), headline, lastSeen, steps, b.containerNo(),
                b.consignorCity(), b.consigneeCity(), b.stage() == Stage.delivered ? "Delivered on" : "Expected delivery",
                Ist.formatDate(eta), b.stage().isOpen() ? Ist.formatDateTime(e.expiresAt()) : "Closed", updates);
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
