package com.freightflow.testsupport;

import com.freightflow.auth.LogSmsSender;
import com.freightflow.common.AppClock;
import com.freightflow.ewb.EwbService;
import com.freightflow.ewb.MockGspClient;
import com.freightflow.extension.ExtensionService;
import com.freightflow.location.LocationService;
import com.freightflow.rail.MockRailStatusClient;
import com.freightflow.rail.RailService;
import com.freightflow.web.PublicController;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Test-only controls for the Playwright journeys: reset and seed, move the clock, run jobs, script mock failures,
 * read the SMS outbox. Loaded only with the {@code e2e} profile, never in production.
 */
@RestController
@Profile("e2e")
@RequestMapping("/api/test")
public class TestController {
    private final ResetService reset;
    private final DemoSeeder seeder;
    private final AppClock clock;
    private final MockGspClient gsp;
    private final MockRailStatusClient railMock;
    private final LogSmsSender sms;
    private final ExtensionService extensions;
    private final EwbService ewbs;
    private final RailService rail;
    private final LocationService locations;
    private final PublicController publicApi;

    public TestController(ResetService reset, DemoSeeder seeder, AppClock clock, MockGspClient gsp,
                          MockRailStatusClient railMock, LogSmsSender sms, ExtensionService extensions, EwbService ewbs,
                          RailService rail, LocationService locations, PublicController publicApi) {
        this.reset = reset;
        this.seeder = seeder;
        this.clock = clock;
        this.gsp = gsp;
        this.railMock = railMock;
        this.sms = sms;
        this.extensions = extensions;
        this.ewbs = ewbs;
        this.rail = rail;
        this.locations = locations;
        this.publicApi = publicApi;
    }

    public record Reset(Boolean seed) {}

    /** Wipes all data, recreates Relink (+ Acme for isolation), sets the clock to T0 and optionally loads the demo. */
    @PostMapping("/reset")
    public synchronized Map<String, Object> reset(@RequestBody(required = false) Reset r) {
        reset.resetToBaseTenants();
        gsp.reset();
        railMock.reset();
        publicApi.resetLimits();
        int n = 0;
        if (r == null || r.seed() == null || r.seed()) n = seeder.seed();
        clock.setFixed(DemoSeeder.T0);
        return Map.of("now", clock.instant(), "bookings", n);
    }

    @GetMapping("/clock")
    public Map<String, Object> clock() { return Map.of("now", clock.instant()); }

    public record SetClock(Instant at) {}

    @PostMapping("/clock")
    public Map<String, Object> setClock(@RequestBody SetClock r) {
        clock.setFixed(r.at());
        return clock();
    }

    public record Advance(Integer minutes, Integer hours, Boolean runJobs) {}

    /** Moves the clock forward. With runJobs (default true) the scheduled jobs run every 15 minutes on the way. */
    @PostMapping("/clock/advance")
    public synchronized Map<String, Object> advance(@RequestBody Advance r) {
        long minutes = (r.minutes() == null ? 0 : r.minutes()) + (r.hours() == null ? 0 : r.hours() * 60L);
        boolean jobs = r.runJobs() == null || r.runJobs();
        Map<String, Integer> done = new LinkedHashMap<>(Map.of("extensions", 0, "partB", 0, "railPolls", 0, "snapshots", 0));
        long left = minutes;
        while (left > 0) {
            long step = jobs ? Math.min(15, left) : left;
            clock.advance(Duration.ofMinutes(step));
            left -= step;
            if (jobs) {
                done.merge("railPolls", rail.pollRunning(), Integer::sum);
                done.merge("partB", ewbs.retryDue(), Integer::sum);
                done.merge("extensions", extensions.runEngine(), Integer::sum);
                done.merge("snapshots", locations.runSnapshot(), Integer::sum);
            }
        }
        Map<String, Object> m = new LinkedHashMap<>(clock());
        m.putAll(done);
        return m;
    }

    @PostMapping("/jobs/{name}")
    public Map<String, Object> job(@PathVariable String name) {
        int n = switch (name) {
            case "auto-extend" -> extensions.runEngine();
            case "part-b-retry" -> ewbs.retryDue();
            case "rail-poll" -> rail.pollRunning();
            case "snapshot" -> locations.runSnapshot();
            default -> throw new IllegalArgumentException("Unknown job " + name);
        };
        return Map.of("job", name, "result", n);
    }

    public record Fail(String op, String kind, Integer times, String ewbNo) {}

    /** Scripts the next GSP calls to fail: op FETCH | PARTB | EXTEND, kind TRANSIENT | REJECT. */
    @PostMapping("/gsp/fail")
    public Map<String, Object> fail(@RequestBody Fail r) {
        if ("ALERT".equals(r.kind())) {
            for (int i = 0; i < (r.times() == null ? 1 : r.times()); i++) gsp.alertNext(r.ewbNo()); // EWB-012
            return Map.of("scheduled", true);
        }
        gsp.failNext(MockGspClient.Op.valueOf(r.op()), MockGspClient.Failure.valueOf(r.kind()),
                r.times() == null ? 1 : r.times(), r.ewbNo());
        return Map.of("scheduled", true);
    }

    @GetMapping("/sms/last")
    public Map<String, Object> lastSms(@RequestParam String mobile) {
        return Map.of("code", sms.lastCode(mobile).orElse(""));
    }
}
