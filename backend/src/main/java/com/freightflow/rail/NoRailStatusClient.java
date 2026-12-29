package com.freightflow.rail;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * RAIL-005: production until ULIP/FOIS access is approved. No feed: rake status comes from manual events only.
 * Chosen with {@code freightflow.rail-feed=none} (the default).
 */
@Component
@ConditionalOnProperty(prefix = "freightflow", name = "rail-feed", havingValue = "none", matchIfMissing = true)
public class NoRailStatusClient implements RailStatusClient {
    @Override
    public Status status(Query q) { return new Status(null, null, List.of()); }
}
