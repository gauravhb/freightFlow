package com.freightflow.web;

import com.freightflow.common.FfProperties;
import com.freightflow.ewb.EwbService;
import com.freightflow.extension.ExtensionService;
import com.freightflow.location.LocationService;
import com.freightflow.rail.RailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled jobs (docs/architecture/overview.md). Each is safe to re-run; the first run after
 * start catches up (EXT-010, LOC-005). Disabled in tests and e2e, which run them on demand.
 */
@Component
public class Jobs {
    private static final Logger log = LoggerFactory.getLogger(Jobs.class);

    private final FfProperties props;
    private final ExtensionService extensions;
    private final EwbService ewbs;
    private final RailService rail;
    private final LocationService locations;

    public Jobs(FfProperties props, ExtensionService extensions, EwbService ewbs, RailService rail,
                LocationService locations) {
        this.props = props;
        this.extensions = extensions;
        this.ewbs = ewbs;
        this.rail = rail;
        this.locations = locations;
    }

    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT15M")
    public void autoExtend() { run("auto-extend", extensions::runEngine); }

    @Scheduled(initialDelayString = "PT40S", fixedDelayString = "PT5M")
    public void partBRetry() { run("part-b-retry", ewbs::retryDue); }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT30M")
    public void railPoll() { run("rail-poll", rail::pollRunning); }

    @Scheduled(initialDelayString = "PT50S", fixedDelayString = "PT10M")
    public void snapshot() { run("snapshot", locations::runSnapshot); }

    private void run(String name, java.util.function.IntSupplier job) {
        if (!props.jobsEnabled()) return;
        try {
            int n = job.getAsInt();
            if (n > 0) log.info("Job {}: {} item(s)", name, n);
        } catch (Exception e) {
            log.error("Job {} failed", name, e); // alerting hook: monitored log line
        }
    }
}
