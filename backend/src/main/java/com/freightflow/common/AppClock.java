package com.freightflow.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * The application's only source of time. Follows the system clock unless a test or the
 * e2e profile moves it (fixed instant or offset). Production code never moves it.
 */
public class AppClock extends Clock {
    private volatile Instant fixed;
    private volatile Duration offset = Duration.ZERO;

    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return this; }

    @Override
    public Instant instant() {
        Instant f = fixed;
        return f != null ? f : Instant.now().plus(offset);
    }

    public synchronized void setFixed(Instant instant) { this.fixed = instant; }

    public synchronized void advance(Duration d) {
        if (fixed != null) fixed = fixed.plus(d); else offset = offset.plus(d);
    }

    public synchronized void useSystemTime() { fixed = null; offset = Duration.ZERO; }

    public boolean isFixed() { return fixed != null; }
}
