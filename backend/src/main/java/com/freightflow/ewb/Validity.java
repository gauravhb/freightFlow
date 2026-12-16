package com.freightflow.ewb;

import com.freightflow.common.Ist;

import java.time.Duration;
import java.time.Instant;

/** EWB validity and extension-window rules (EXT-001..EXT-003). */
public final class Validity {
    public static final Duration WINDOW = Duration.ofHours(8);
    /** Normal cargo: 200 km per day. Ship legs (20 km/day) are out of scope; this is the seam. */
    public static final int KM_PER_DAY = 200;

    private Validity() {}

    /** 1 day per 200 km or part, minimum 1. */
    public static int days(int km) {
        return Math.max(1, (km + KM_PER_DAY - 1) / KM_PER_DAY);
    }

    /** Validity starting at {@code from} for {@code km}: ends 23:59 IST on (start date + days). */
    public static Instant expiry(Instant from, int km) {
        return Ist.endOfDay(Ist.date(from).plusDays(days(km)));
    }

    public static Instant windowOpens(Instant expiry) { return expiry.minus(WINDOW); }

    public static Instant windowCloses(Instant expiry) { return expiry.plus(WINDOW); }

    /** EXT-002: from 8 hours before to 8 hours after expiry, both ends included. */
    public static boolean windowOpen(Instant expiry, Instant now) {
        return !now.isBefore(windowOpens(expiry)) && !now.isAfter(windowCloses(expiry));
    }
}
