package com.freightflow.web;

import com.freightflow.common.ApiErrorHandler;
import com.freightflow.common.AppClock;
import com.freightflow.tracking.TrackingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Public tracking API, no sign-in (docs/specs/public-tracking.md). */
@RestController
public class PublicController {
    /** TRK-008: requests per IP per minute. */
    static final int LIMIT_PER_MINUTE = 60;

    private final TrackingService tracking;
    private final Map<String, long[]> windows = new ConcurrentHashMap<>();

    public PublicController(TrackingService tracking) { this.tracking = tracking; }

    @GetMapping("/api/v1/public/track/{token}")
    public ResponseEntity<?> track(@PathVariable String token, HttpServletRequest req) {
        if (!allow(req.getRemoteAddr()))
            return ApiErrorHandler.problem(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests. Try again in a minute.");
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(tracking.track(token));
    }

    /** TRK-010: the LR page. */
    @GetMapping("/api/v1/public/track/lr/{token}")
    public ResponseEntity<?> trackLr(@PathVariable String token, HttpServletRequest req) {
        if (!allow(req.getRemoteAddr()))
            return ApiErrorHandler.problem(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests. Try again in a minute.");
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(tracking.trackLr(token));
    }

    /** Fixed one-minute window per IP (wall clock, not the business clock). */
    boolean allow(String ip) {
        long minute = System.currentTimeMillis() / 60_000;
        long[] w = windows.compute(ip, (k, v) -> v == null || v[0] != minute ? new long[]{minute, 1} : new long[]{minute, v[1] + 1});
        if (windows.size() > 10_000) windows.entrySet().removeIf(e -> e.getValue()[0] != minute);
        return w[1] <= LIMIT_PER_MINUTE;
    }

    public void resetLimits() { windows.clear(); }
}
