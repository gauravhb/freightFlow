package com.freightflow.web;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.booking.Stage;
import com.freightflow.common.AppClock;
import com.freightflow.common.Current;
import com.freightflow.exception.ExceptionService;
import com.freightflow.extension.ExtensionService;
import com.freightflow.rail.RailService;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Rail tracker, auto-extend, exceptions and control tower screens. */
@RestController
@RequestMapping("/api/v1")
public class OpsController {
    private final RailService rail;
    private final ExtensionService extensions;
    private final ExceptionService exceptions;
    private final BookingRepo bookings;
    private final AppClock clock;
    private final com.freightflow.rail.EtRrService etrr;

    public OpsController(RailService rail, ExtensionService extensions, ExceptionService exceptions, BookingRepo bookings,
                         AppClock clock, com.freightflow.rail.EtRrService etrr) {
        this.etrr = etrr;
        this.rail = rail;
        this.extensions = extensions;
        this.exceptions = exceptions;
        this.bookings = bookings;
        this.clock = clock;
    }

    @GetMapping("/rail/tracker")
    public List<RailService.TrackerRow> tracker(@RequestParam(required = false) String status,
                                                @RequestParam(required = false) String q) {
        return rail.tracker(Current.tenantId(), status, q);
    }

    public record EtRrUpload(String fileName, String pdfBase64) {}

    /** RAIL-012: upload and preview (nothing is linked yet). Base64 inside JSON keeps the JSON-only write rule. */
    @PostMapping("/rail/ett-rr")
    public com.freightflow.rail.EtRrService.Preview uploadEtRr(@RequestBody EtRrUpload r) {
        return etrr.upload(Current.tenantId(), r.fileName(), r.pdfBase64(), Current.actor());
    }

    @GetMapping("/rail/ett-rr/{id}")
    public com.freightflow.rail.EtRrService.Preview etRr(@PathVariable long id) { return etrr.preview(Current.tenantId(), id); }

    public record EtRrConfirm(String fnr) {}

    @PostMapping("/rail/ett-rr/{id}/confirm")
    public com.freightflow.rail.EtRrService.Preview confirmEtRr(@PathVariable long id, @RequestBody(required = false) EtRrConfirm r) {
        return etrr.confirm(Current.tenantId(), id, r == null ? null : r.fnr(), Current.actor());
    }

    @GetMapping("/extensions/upcoming")
    public List<ExtensionService.Upcoming> upcoming() { return extensions.upcoming(Current.tenantId()); }

    @GetMapping("/extensions/log")
    public List<ExtensionService.LogRow> log() { return extensions.recentLog(Current.tenantId(), 20); }

    /** EXT-005 "Run now": runs the engine (all tenants share one engine; results shown per tenant). */
    @PostMapping("/extensions/run")
    public Map<String, Object> run() {
        int filed = extensions.runEngine();
        return Map.of("filed", filed, "upcoming", extensions.upcoming(Current.tenantId()));
    }

    @GetMapping("/exceptions")
    public List<ExceptionService.Exc> exceptions(@RequestParam(required = false) String type) {
        return exceptions.list(Current.tenantId(), type);
    }

    public record Ack(List<String> keys) {}

    @PostMapping("/exceptions/ack")
    public Map<String, Object> ack(@RequestBody Ack r) {
        int n = exceptions.acknowledge(Current.tenantId(), r.keys(), Current.actor());
        return Map.of("acknowledged", n, "exceptions", exceptions.list(Current.tenantId(), null));
    }

    public record Take(String key) {}

    /** EXC-013. */
    @PostMapping("/exceptions/take")
    public Map<String, Object> take(@RequestBody Take r) {
        exceptions.take(Current.tenantId(), r.key(), Current.actor());
        return Map.of("exceptions", exceptions.list(Current.tenantId(), null));
    }

    /** TWR-001..TWR-006. */
    @GetMapping("/control-tower/summary")
    public Map<String, Object> summary() {
        long t = Current.tenantId();
        Instant now = clock.instant();
        List<Booking> open = bookings.open(t);
        List<ExtensionService.Upcoming> up = extensions.upcoming(t);
        long expiring24 = up.stream().filter(u -> u.expiresAt().isAfter(now)
                && !u.expiresAt().isAfter(now.plus(Duration.ofHours(24)))).count();
        long windows = up.stream().filter(ExtensionService.Upcoming::windowOpen).count();
        List<ExceptionService.Exc> exc = exceptions.list(t, null);
        Map<String, Long> byStage = new LinkedHashMap<>();
        for (Stage s : Stage.values())
            if (s.isOpen()) byStage.put(s.name(), open.stream().filter(b -> b.stage() == s).count());
        List<ExtensionService.Upcoming> soon = up.stream().filter(u -> u.expiresAt().isAfter(now)
                && !u.expiresAt().isAfter(now.plus(Duration.ofHours(36)))).limit(5).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("now", now);
        m.put("inTransit", open.size());
        m.put("expiring24h", expiring24);
        m.put("windowsOpen", windows);
        m.put("needAttention", exc.size());
        m.put("byStage", byStage);
        m.put("stageLabels", Arrays.stream(Stage.values()).filter(Stage::isOpen)
                .collect(LinkedHashMap::new, (mm, s) -> mm.put(s.name(), s.label()), Map::putAll));
        m.put("topExceptions", exc.stream().limit(5).toList());
        m.put("expiringSoon", soon);
        return m;
    }
}
