package com.freightflow.rail;

import com.freightflow.common.AppClock;
import com.freightflow.common.RouteCatalog;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mock rail feed. A rake departs 6 h after its RR is first linked and runs at ~28 km/h through
 * the route's stations. Only events up to "now" are returned, deliberately in reverse order
 * (rail data arrives out of order: RAIL-006). Tests can add delays per FNR.
 * <p>
 * Development and tests only ({@code freightflow.rail-feed=mock}); never in production (RAIL-005).
 */
@Component
@ConditionalOnProperty(prefix = "freightflow", name = "rail-feed", havingValue = "mock")
public class MockRailStatusClient implements RailStatusClient {
    static final Duration LOADING = Duration.ofHours(6);
    static final double KMH = 28.0;

    private final AppClock clock;
    private final Map<String, Duration> delays = new ConcurrentHashMap<>();

    public MockRailStatusClient(AppClock clock) { this.clock = clock; }

    public void reset() { delays.clear(); }

    /** Add a delay to a rake's arrival (and intermediate stations after departure). */
    public void delay(String fnr, Duration d) { delays.merge(fnr, d, Duration::plus); }

    @Override
    public Status status(Query q) {
        Instant dep = q.linkedAt().plus(LOADING);
        Duration run = Duration.ofMinutes(Math.round(q.railKm() / KMH * 60)).plus(delays.getOrDefault(q.fnr(), Duration.ZERO));
        Instant eta = dep.plus(run);
        List<String> stations = RouteCatalog.route(q.fromStation(), q.toStation(), q.railKm()).stations();
        List<RakeEvent> all = new ArrayList<>();
        all.add(new RakeEvent(q.fromStation(), "RR issued, loading complete", dep.minus(Duration.ofHours(2))));
        all.add(new RakeEvent(q.fromStation(), "Departed", dep));
        for (int i = 0; i < stations.size(); i++) {
            Instant at = dep.plus(run.multipliedBy(i + 1).dividedBy(stations.size() + 1));
            all.add(new RakeEvent(stations.get(i), "Passed", at));
        }
        all.add(new RakeEvent(q.toStation(), "Arrived", eta));
        Instant now = clock.instant();
        List<RakeEvent> known = new ArrayList<>(all.stream().filter(e -> !e.at().isAfter(now)).toList());
        Collections.reverse(known);
        return new Status(dep, eta, known);
    }
}
