package com.freightflow.charges;

import com.freightflow.booking.Booking;
import com.freightflow.common.AppClock;
import com.freightflow.common.Money;
import com.freightflow.tenancy.TenantService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Freight and ground rent (docs/specs/charges.md). */
@Service
public class ChargesService {
    private final TenantService tenants;
    private final AppClock clock;

    public ChargesService(TenantService tenants, AppClock clock) {
        this.tenants = tenants;
        this.clock = clock;
    }

    public record Line(String label, long paise, String amount) {}

    public record GroundRent(String terminal, long dwellHours, long hoursOver, long days, long paise, String amount,
                             boolean running) {}

    public record Charges(List<Line> freight, Line allIn, List<GroundRent> groundRent, Line groundRentTotal, Line total,
                          int freeTimeHours, String ratePerDay, boolean finalised) {}

    public Charges of(Booking b) {
        TenantService.Settings s = tenants.settings(b.tenantId());
        Instant now = clock.instant();
        List<Line> freight = List.of(
                line("First mile", b.freightFirstMilePaise()),
                line("Rail", b.freightRailPaise()),
                line("Last mile", b.freightLastMilePaise()));
        List<GroundRent> gr = new ArrayList<>();
        if (b.gateInAt() != null) {
            Instant end = b.railLinkedAt() != null ? b.railLinkedAt() : now;
            gr.add(groundRent(b.originTerminal(), b.gateInAt(), end, b.railLinkedAt() == null, s));
        }
        if (b.arrivedAt() != null) {
            Instant end = b.gateOutAt() != null ? b.gateOutAt() : now;
            gr.add(groundRent(b.destTerminal(), b.arrivedAt(), end, b.gateOutAt() == null, s));
        }
        long grTotal = gr.stream().mapToLong(GroundRent::paise).sum();
        return new Charges(freight, line("All-in door to door", b.freightAllInPaise()), gr,
                line("Ground rent", grTotal), line("Total", b.freightAllInPaise() + grTotal), s.freeTimeHours(),
                Money.inr(s.groundRentPerDayPaise()), !b.stage().isOpen());
    }

    /** CHG-003: per started day beyond free time. */
    static GroundRent groundRent(String terminal, Instant from, Instant to, boolean running, TenantService.Settings s) {
        long dwellMin = Math.max(0, Duration.between(from, to).toMinutes());
        long overMin = Math.max(0, dwellMin - s.freeTimeHours() * 60L);
        long days = overMin == 0 ? 0 : (overMin + 24 * 60 - 1) / (24 * 60);
        long paise = days * s.groundRentPerDayPaise();
        return new GroundRent(terminal, dwellMin / 60, (overMin + 59) / 60, days, paise, Money.inr(paise), running);
    }

    private static Line line(String label, long paise) { return new Line(label, paise, Money.inr(paise)); }
}
