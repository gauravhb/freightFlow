package com.freightflow.web;

import com.freightflow.booking.Booking;
import com.freightflow.booking.BookingRepo;
import com.freightflow.booking.BookingService;
import com.freightflow.common.Current;
import com.freightflow.common.Db;
import com.freightflow.common.RouteCatalog;
import com.freightflow.ewb.EwbService;
import com.freightflow.ewb.GspClient;
import com.freightflow.exception.ExceptionService;
import com.freightflow.extension.ExtensionService;
import com.freightflow.location.LocationService;
import com.freightflow.lr.LrPdf;
import com.freightflow.lr.LrService;
import com.freightflow.rail.RailService;
import com.freightflow.tenancy.TenantService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

/** Bookings and everything on the booking detail tabs. */
@RestController
@RequestMapping("/api/v1")
public class BookingController {
    private final JdbcClient db;
    private final BookingRepo repo;
    private final BookingService bookings;
    private final EwbService ewbs;
    private final LrService lrs;
    private final LrPdf pdf;
    private final RailService rail;
    private final LocationService locations;
    private final ExtensionService extensions;
    private final ExceptionService exceptions;
    private final TenantService tenants;

    public BookingController(JdbcClient db, BookingRepo repo, BookingService bookings, EwbService ewbs, LrService lrs,
                             LrPdf pdf, RailService rail, LocationService locations, ExtensionService extensions,
                             ExceptionService exceptions, TenantService tenants) {
        this.db = db;
        this.repo = repo;
        this.bookings = bookings;
        this.ewbs = ewbs;
        this.lrs = lrs;
        this.pdf = pdf;
        this.rail = rail;
        this.locations = locations;
        this.extensions = extensions;
        this.exceptions = exceptions;
        this.tenants = tenants;
    }

    @GetMapping("/terminals")
    public List<String> terminals() { return RouteCatalog.TERMINALS; }

    /** LOC-008: states for manual location entry, and catalog places with their state and PIN. */
    @GetMapping("/places")
    public Map<String, Object> places() {
        List<com.freightflow.common.Places.Place> known = new ArrayList<>();
        for (String t : RouteCatalog.TERMINALS) com.freightflow.common.Places.find(t).ifPresent(known::add);
        return Map.of("states", com.freightflow.common.Places.STATES, "terminals", known);
    }

    // ---------- list (BKG-011, BKG-012) ----------

    public record Row(long id, String bookingNo, String containerNo, String containerSize, String invoiceNo, String ewbNo,
                      String lrNo, String lrVersion, String rrNo, String fnr, String originTerminal, String destTerminal, String originCity,
                      String destCity, String consignor, String consignee, String stage, String stageLabel,
                      Instant ewbExpiresAt, boolean open, Instant createdAt) {}

    @GetMapping("/bookings")
    public List<Row> list(@RequestParam(required = false) String q, @RequestParam(required = false) String stage) {
        long t = Current.tenantId();
        String needle = q == null ? "" : "%" + q.trim().replaceAll("\\s+", "").toLowerCase() + "%";
        return db.sql("""
                select b.*, l.lr_no, l.current_version, r.rr_no, r.fnr, e.expires_at
                from booking b join lr l on l.booking_id = b.id join ewb e on e.booking_id = b.id
                left join rake r on r.id = b.rake_id
                where b.tenant_id = :t
                  and (:stage = '' or b.stage = :stage or (:stage = 'open' and b.stage <> 'delivered'))
                  and (:q = '' or lower(replace(concat_ws('|', b.booking_no, b.container_no, b.invoice_no, b.ewb_no, l.lr_no,
                       r.rr_no, r.fnr, b.consignor_name, b.consignee_name, b.fm_vehicle, b.lm_vehicle), ' ', '')) like :q)
                order by (b.stage = 'delivered'), b.created_at desc""")
                .param("t", t).param("stage", stage == null ? "" : stage).param("q", needle.isEmpty() ? "" : needle)
                .query((rs, n) -> {
                    var st = com.freightflow.booking.Stage.valueOf(rs.getString("stage"));
                    return new Row(rs.getLong("id"), rs.getString("booking_no"), rs.getString("container_no"),
                            rs.getString("container_size"), rs.getString("invoice_no"), rs.getString("ewb_no"),
                            rs.getString("lr_no"), rs.getString("current_version"), rs.getString("rr_no"), rs.getString("fnr"),
                            rs.getString("origin_terminal"), rs.getString("dest_terminal"), rs.getString("consignor_city"),
                            rs.getString("consignee_city"), rs.getString("consignor_name"), rs.getString("consignee_name"),
                            st.name(), st.label(), Db.instant(rs, "expires_at"), st.isOpen(), Db.instant(rs, "created_at"));
                }).list();
    }

    // ---------- create (BKG-002..BKG-006) ----------

    public record EwbFetch(String ewbNo) {}

    @PostMapping("/ewb/fetch")
    public GspClient.EwbInfo fetchEwb(@RequestBody EwbFetch r) {
        return ewbs.fetchForBooking(Current.tenantId(), r.ewbNo(), Current.actor());
    }

    @PostMapping("/bookings")
    public ResponseEntity<Map<String, Object>> create(@RequestBody BookingService.NewBooking r) {
        Booking b = bookings.create(Current.tenantId(), r, Current.actor());
        return ResponseEntity.status(201).body(detail(b.id()));
    }

    // ---------- detail ----------

    @GetMapping("/bookings/{id}")
    public Map<String, Object> detail(@PathVariable long id) {
        long t = Current.tenantId();
        Booking b = repo.get(t, id);
        EwbService.Ewb e = ewbs.forBooking(id);
        LrService.Lr lr = lrs.forBooking(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("booking", b);
        m.put("stageLabel", b.stage().label());
        m.put("bookingUrl", lrs.bookingUrl(b)); // TRK-001, TRK-006
        m.put("lrUrl", lrs.lrUrl(id));
        m.put("lr", Map.of("lrNo", lr.lrNo(), "currentVersion", lr.currentVersion()));
        Map<String, Object> ewb = new LinkedHashMap<>();
        ewb.put("ewb", e);
        ewb.put("partB", ewbs.partB(e.id()));
        ewb.put("extensions", extensions.log(e.id()));
        ewb.put("status", b.stage().isOpen() ? extensions.upcoming(b) : null);
        m.put("ewb", ewb);
        if (b.rakeId() != null) {
            RailService.Rake r = rail.rake(b.rakeId());
            m.put("rail", Map.of("rake", r, "docNo", r.docNo(), "events", rail.events(r.id())));
        } else m.put("rail", null);
        m.put("exceptions", exceptions.forBooking(b, tenants.settings(t).freeTimeHours()));
        return m;
    }

    @PostMapping("/bookings/{id}/gate-in")
    public Map<String, Object> gateIn(@PathVariable long id) {
        bookings.gateIn(Current.tenantId(), id, Current.actor());
        return detail(id);
    }

    @PostMapping("/bookings/{id}/last-mile")
    public Map<String, Object> lastMile(@PathVariable long id, @RequestBody BookingService.LastMile r) {
        bookings.lastMile(Current.tenantId(), id, r, Current.actor());
        return detail(id);
    }

    @PostMapping("/bookings/{id}/pod")
    public Map<String, Object> pod(@PathVariable long id, @RequestBody BookingService.Pod r) {
        bookings.pod(Current.tenantId(), id, r, Current.actor());
        return detail(id);
    }

    // ---------- LR ----------

    @GetMapping("/bookings/{id}/lr")
    public Map<String, Object> lr(@PathVariable long id) {
        repo.get(Current.tenantId(), id);
        LrService.Lr lr = lrs.forBooking(id);
        return Map.of("lrNo", lr.lrNo(), "currentVersion", lr.currentVersion(), "versions", lrs.versions(id));
    }

    /** LR-008, LR-010. */
    @GetMapping("/bookings/{id}/lr/versions/{v}/pdf")
    public ResponseEntity<byte[]> lrPdf(@PathVariable long id, @PathVariable String v) {
        repo.get(Current.tenantId(), id);
        LrService.Version ver = lrs.version(id, v);
        String name = lrs.forBooking(id).lrNo().replace('/', '-') + (ver.superseded() ? "-v" + v : "") + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(pdf.render(ver));
    }

    // ---------- EWB actions ----------

    /** EWB-007: File Part B now. */
    @PostMapping("/bookings/{id}/ewb/partb")
    public Map<String, Object> filePartB(@PathVariable long id) {
        Booking b = repo.get(Current.tenantId(), id);
        RailService.Rake rake = b.rakeId() == null ? null : rail.rake(b.rakeId());
        ewbs.fileExpectedNow(b, rake == null ? null : rake.rrNo(), rake == null ? null : rake.docNo(),
                locations.currentPlace(b), Current.actor());
        return detail(id);
    }

    /** EXT-008: manual extension / retry. */
    @PostMapping("/bookings/{id}/ewb/extend")
    public Map<String, Object> extend(@PathVariable long id) {
        extensions.extendNow(Current.tenantId(), id, Current.actor());
        return detail(id);
    }

    public record AutoExtend(boolean autoExtend) {}

    /** EXT-007. */
    @PatchMapping("/bookings/{id}/ewb")
    public Map<String, Object> autoExtend(@PathVariable long id, @RequestBody AutoExtend r) {
        extensions.setAuto(Current.tenantId(), id, r.autoExtend(), Current.actor());
        return detail(id);
    }

    // ---------- rail ----------

    public record RailLink(String rrNo, String fnr) {}

    @PutMapping("/bookings/{id}/rail")
    public Map<String, Object> linkRail(@PathVariable long id, @RequestBody RailLink r) {
        rail.link(Current.tenantId(), id, r.rrNo(), r.fnr(), Current.actor());
        return detail(id);
    }

    public record RailEvent(String station, String event, Instant at, Instant eta) {}

    /** RAIL-013: manual station event for the booking's rake. */
    @PostMapping("/bookings/{id}/rail/events")
    public Map<String, Object> railEvent(@PathVariable long id, @RequestBody RailEvent r) {
        rail.manualEvent(Current.tenantId(), id, r.station(), r.event(), r.at(), r.eta(), Current.actor());
        return detail(id);
    }

    // ---------- locations ----------

    @GetMapping("/bookings/{id}/locations")
    public List<LocationService.Row> locations(@PathVariable long id) {
        return locations.history(Current.tenantId(), id);
    }

    public record NewLocation(String place, String state, String pin, Instant at, String note) {}

    @PostMapping("/bookings/{id}/locations")
    public List<LocationService.Row> addLocation(@PathVariable long id, @RequestBody NewLocation r) {
        locations.addManual(Current.tenantId(), id, r.place(), r.state(), r.pin(), r.at(), r.note(), Current.actor());
        return locations.history(Current.tenantId(), id);
    }
}
