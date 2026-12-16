package com.freightflow.booking;

import com.freightflow.common.*;
import com.freightflow.ewb.EwbService;
import com.freightflow.ewb.GspClient;
import com.freightflow.location.LocationService;
import com.freightflow.lr.LrService;
import com.freightflow.tenancy.TenantService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;

/** Booking lifecycle (docs/specs/booking.md). */
@Service
public class BookingService {
    static final Set<String> PAYMENT_MODES = Set.of("PAID", "TO PAY", "BILLING");

    private final JdbcClient db;
    private final BookingRepo repo;
    private final EwbService ewbs;
    private final LrService lrs;
    private final LocationService locations;
    private final NumberSequenceService numbers;
    private final TenantService tenants;
    private final AuditService audit;
    private final AppClock clock;
    private final SecureRandom random = new SecureRandom();

    public BookingService(JdbcClient db, BookingRepo repo, EwbService ewbs, LrService lrs, LocationService locations,
                          NumberSequenceService numbers, TenantService tenants, AuditService audit, AppClock clock) {
        this.db = db;
        this.repo = repo;
        this.ewbs = ewbs;
        this.lrs = lrs;
        this.locations = locations;
        this.numbers = numbers;
        this.tenants = tenants;
        this.audit = audit;
        this.clock = clock;
    }

    public record NewBooking(String ewbNo, String containerNo, String containerSize, String sealNo,
                             Double grossWeightTonnes, String originTerminal, String destTerminal, String paymentMode,
                             Long freightFirstMile, Long freightRail, Long freightLastMile,
                             String vehicle, String driver, String driverMobile) {}

    /** BKG-002..BKG-006. */
    @Transactional
    public Booking create(long tenantId, NewBooking r, String actor) {
        String container = norm(r.containerNo());
        if (!ContainerNo.valid(container))
            throw ApiException.invalid("BAD_CONTAINER", "Container number is not valid (4 letters, 7 digits, check digit).");
        if (!"20".equals(r.containerSize()) && !"40".equals(r.containerSize()))
            throw ApiException.invalid("BAD_SIZE", "Size must be 20 or 40.");
        if (blank(r.sealNo())) throw ApiException.invalid("SEAL_REQUIRED", "Enter the seal number.");
        if (r.grossWeightTonnes() == null || r.grossWeightTonnes() <= 0 || r.grossWeightTonnes() > 40)
            throw ApiException.invalid("BAD_WEIGHT", "Gross weight must be between 0 and 40 tonnes.");
        if (!RouteCatalog.isTerminal(r.originTerminal()) || !RouteCatalog.isTerminal(r.destTerminal()))
            throw ApiException.invalid("BAD_TERMINAL", "Choose terminals from the list.");
        if (r.originTerminal().equals(r.destTerminal()))
            throw ApiException.invalid("SAME_TERMINAL", "Origin and destination terminals must differ.");
        if (!PAYMENT_MODES.contains(r.paymentMode())) throw ApiException.invalid("BAD_PAYMENT", "Choose a payment mode.");
        long fm = nn(r.freightFirstMile()), rail = nn(r.freightRail()), lm = nn(r.freightLastMile());
        if (fm < 0 || rail < 0 || lm < 0) throw ApiException.invalid("BAD_FREIGHT", "Freight cannot be negative.");
        String vehicle = normVehicle(r.vehicle());
        if (vehicle.length() < 6) throw ApiException.invalid("BAD_VEHICLE", "Enter the truck number.");
        if (blank(r.driver())) throw ApiException.invalid("DRIVER_REQUIRED", "Enter the driver's name.");
        String mobile = r.driverMobile() == null ? "" : r.driverMobile().replaceAll("\\D", "");
        if (!mobile.matches("[6-9]\\d{9}")) throw ApiException.invalid("BAD_MOBILE", "Enter the driver's 10-digit mobile.");

        GspClient.EwbInfo info = ewbs.fetchForBooking(tenantId, r.ewbNo(), actor);
        if (exists("select count(*) from booking where tenant_id=? and ewb_no=?", tenantId, info.ewbNo()))
            throw ApiException.conflict("EWB_IN_USE", "This e-Way Bill is already on a booking.");
        if (exists("select count(*) from booking where tenant_id=? and container_no=? and stage<>'delivered'", tenantId, container))
            throw ApiException.conflict("CONTAINER_IN_USE", "This container is already on an open booking.");

        Instant now = clock.instant();
        String day = Ist.ddmmyy(now);
        String bookingNo = "BKG-" + day + "-" + String.format("%04d", numbers.next(tenantId, "BKG", day));
        RouteCatalog.Route route = RouteCatalog.route(r.originTerminal(), r.destTerminal(), info.distanceKm());
        long id = db.sql("""
                insert into booking(tenant_id, booking_no, stage, ewb_no, invoice_no, invoice_date, invoice_value_paise,
                  consignor_name, consignor_gstin, consignor_city, consignee_name, consignee_gstin, consignee_city,
                  goods, hsn, packages, distance_km, origin_terminal, dest_terminal, first_mile_km, rail_km, last_mile_km,
                  container_no, container_size, seal_no, gross_weight_kg, payment_mode,
                  freight_first_mile_paise, freight_rail_paise, freight_last_mile_paise,
                  fm_vehicle, fm_driver, fm_driver_mobile, tracking_token, created_by, created_at)
                values (?,?,'road1',?,?,?,?, ?,?,?,?,?,?, ?,?,?,?,?,?,?,?,?, ?,?,?,?,?, ?,?,?, ?,?,?,?,?,?) returning id""")
                .params(tenantId, bookingNo, info.ewbNo(), info.invoiceNo(), info.invoiceDate(), info.invoiceValuePaise(),
                        info.consignor().name(), info.consignor().gstin(), info.consignor().city(),
                        info.consignee().name(), info.consignee().gstin(), info.consignee().city(),
                        info.goods(), info.hsn(), info.packages(), info.distanceKm(), r.originTerminal(), r.destTerminal(),
                        route.firstMileKm(), route.railKm(), route.lastMileKm(),
                        container, r.containerSize(), r.sealNo().trim().toUpperCase(),
                        (int) Math.round(r.grossWeightTonnes() * 1000), r.paymentMode(),
                        fm * 100, rail * 100, lm * 100, vehicle, r.driver().trim(), mobile, token(), actor, Db.ts(now))
                .query(Long.class).single();
        ewbs.create(tenantId, id, info, tenants.settings(tenantId).autoExtendDefault());
        Booking b = repo.get(tenantId, id);
        lrs.issue(b, actor);
        locations.add(tenantId, id, info.consignor().city(), "OPS", now, "Truck " + vehicle + " at consignor", actor);
        audit.log(tenantId, actor, "Booking created, LR issued", id, bookingNo + " EWB " + info.ewbNo(), "Success");
        ewbs.file(b, "road1", vehicle, info.consignor().city(), actor); // BKG-005: failures raise an exception, not an error
        return b;
    }

    /** BKG-008: container entered the origin terminal. */
    @Transactional
    public Booking gateIn(long tenantId, long id, String actor) {
        Booking b = repo.lock(tenantId, id);
        requireStage(b, Stage.road1, "Gate-in is recorded when the container is on its first-mile truck.");
        Instant now = clock.instant();
        db.sql("update booking set stage='terminal', gate_in_at=? where id=?").params(Db.ts(now), id).update();
        locations.add(tenantId, id, b.originTerminal(), "TERMINAL", now, "Gate-in", actor);
        audit.log(tenantId, actor, "Gate-in recorded", id, b.originTerminal(), "Success");
        return repo.get(tenantId, id);
    }

    public record LastMile(String vehicle, String driver, String driverMobile) {}

    /** BKG-009: last-mile truck at gate-out: new LR version and Part B to the truck. */
    @Transactional
    public Booking lastMile(long tenantId, long id, LastMile r, String actor) {
        Booking b = repo.lock(tenantId, id);
        requireStage(b, Stage.arrived, "The last-mile truck is recorded when the container is at the destination terminal.");
        String vehicle = normVehicle(r.vehicle());
        if (vehicle.length() < 6) throw ApiException.invalid("BAD_VEHICLE", "Enter the truck number.");
        if (blank(r.driver())) throw ApiException.invalid("DRIVER_REQUIRED", "Enter the driver's name.");
        String mobile = r.driverMobile() == null ? "" : r.driverMobile().replaceAll("\\D", "");
        if (!mobile.matches("[6-9]\\d{9}")) throw ApiException.invalid("BAD_MOBILE", "Enter the driver's 10-digit mobile.");
        Instant now = clock.instant();
        db.sql("update booking set stage='road2', lm_vehicle=?, lm_driver=?, lm_driver_mobile=?, gate_out_at=? where id=?")
                .params(vehicle, r.driver().trim(), mobile, Db.ts(now), id).update();
        Booking nb = repo.get(tenantId, id);
        String v = lrs.revise(nb, "Last-mile truck " + vehicle + " added", actor);
        locations.add(tenantId, id, b.destTerminal(), "TERMINAL", now, "Gate-out on truck " + vehicle, actor);
        audit.log(tenantId, actor, "Last-mile truck recorded, LR v" + v, id, vehicle, "Success");
        ewbs.file(nb, "road2", vehicle, b.destTerminal(), actor);
        return nb;
    }

    public record Pod(String receivedBy, String note) {}

    /** BKG-010: proof of delivery closes the booking. */
    @Transactional
    public Booking pod(long tenantId, long id, Pod r, String actor) {
        Booking b = repo.lock(tenantId, id);
        requireStage(b, Stage.road2, "POD is recorded when the container is on its last-mile truck.");
        if (blank(r.receivedBy())) throw ApiException.invalid("RECEIVER_REQUIRED", "Enter who received the container.");
        Instant now = clock.instant();
        db.sql("update booking set stage='delivered', delivered_at=?, pod_received_by=?, pod_note=? where id=?")
                .params(Db.ts(now), r.receivedBy().trim(), r.note() == null ? "" : r.note().trim(), id).update();
        ewbs.close(id);
        locations.add(tenantId, id, b.consigneeCity(), "OPS", now, "Delivered · POD received by " + r.receivedBy().trim(), actor);
        audit.log(tenantId, actor, "POD recorded, booking closed", id, r.receivedBy(), "Success");
        return repo.get(tenantId, id);
    }

    /** Used by the rail module: container on rail. */
    @Transactional
    public void markOnRail(Booking b, long rakeId) {
        db.sql("update booking set stage='rail', rake_id=?, rail_linked_at=coalesce(rail_linked_at, ?) where id=?")
                .params(rakeId, Db.ts(clock.instant()), b.id()).update();
    }

    /** Used by the rail module: rake reached the destination terminal. */
    @Transactional
    public void markArrived(Booking b, Instant at) {
        db.sql("update booking set stage='arrived', arrived_at=? where id=? and stage='rail'").params(Db.ts(at), b.id()).update();
    }

    /** CHG-005: changing freight creates a new LR version. Amounts in rupees. */
    @Transactional
    public Booking updateFreight(long tenantId, long id, long fm, long rail, long lm, String actor) {
        Booking b = repo.lock(tenantId, id);
        if (!b.stage().isOpen()) throw ApiException.conflict("CHARGES_FINAL", "Charges are final after delivery.");
        if (fm < 0 || rail < 0 || lm < 0) throw ApiException.invalid("BAD_FREIGHT", "Freight cannot be negative.");
        if (fm * 100 == b.freightFirstMilePaise() && rail * 100 == b.freightRailPaise() && lm * 100 == b.freightLastMilePaise())
            return b;
        db.sql("update booking set freight_first_mile_paise=?, freight_rail_paise=?, freight_last_mile_paise=? where id=?")
                .params(fm * 100, rail * 100, lm * 100, id).update();
        Booking nb = repo.get(tenantId, id);
        String v = lrs.revise(nb, "Freight changed", actor);
        audit.log(tenantId, actor, "Freight changed, LR v" + v, id, fm + "/" + rail + "/" + lm, "Success");
        return nb;
    }

    private static void requireStage(Booking b, Stage s, String msg) {
        if (b.stage() != s) throw ApiException.conflict("STAGE_ORDER", msg);
    }

    private boolean exists(String sql, Object... p) {
        return db.sql(sql).params(p).query(Integer.class).single() > 0;
    }

    private String token() {
        byte[] b = new byte[18]; // 144 bits (TRK-001)
        random.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String norm(String s) { return s == null ? "" : s.replaceAll("\\s", "").toUpperCase(); }

    /** "mh12ab1234" → "MH 12 AB 1234" when it has the usual shape; otherwise upper-case as typed. */
    static String normVehicle(String s) {
        String c = norm(s);
        var m = java.util.regex.Pattern.compile("([A-Z]{2})(\\d{1,2})([A-Z]{0,3})(\\d{1,4})").matcher(c);
        if (m.matches()) return (m.group(1) + " " + m.group(2) + " " + m.group(3) + " " + m.group(4)).replace("  ", " ");
        return s == null ? "" : s.trim().toUpperCase();
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    private static long nn(Long v) { return v == null ? 0 : v; }
}
