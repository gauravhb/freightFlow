package com.freightflow.rail;

import java.time.Instant;
import java.util.List;

/** Rake running status by FNR. Mock now; FOIS / ULIP later (RAIL-005). */
public interface RailStatusClient {

    record Query(String rrNo, String fnr, String fromStation, String toStation, Instant linkedAt, int railKm) {}

    record RakeEvent(String station, String type, Instant at) {}

    /** Events known so far (any order) and the current ETA at the destination terminal. */
    record Status(Instant departedAt, Instant eta, List<RakeEvent> events) {}

    Status status(Query q);
}
