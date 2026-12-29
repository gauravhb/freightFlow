package com.freightflow.lr;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freightflow.booking.Booking;
import com.freightflow.common.*;
import com.freightflow.ewb.EwbService;
import com.freightflow.tenancy.TenantService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lorry receipts: numbering, append-only versions, content snapshots (docs/specs/lr.md). */
@Service
public class LrService {
    private final JdbcClient db;
    private final NumberSequenceService numbers;
    private final TenantService tenants;
    private final EwbService ewbs;
    private final AppClock clock;
    private final ObjectMapper json;
    private final FfProperties props;

    public LrService(JdbcClient db, NumberSequenceService numbers, TenantService tenants, EwbService ewbs,
                     AppClock clock, ObjectMapper json, FfProperties props) {
        this.db = db;
        this.numbers = numbers;
        this.tenants = tenants;
        this.ewbs = ewbs;
        this.clock = clock;
        this.json = json;
        this.props = props;
    }

    public record Lr(long id, long bookingId, String lrNo, String currentVersion, String trackingToken) {}

    public record Version(String version, Instant createdAt, String createdBy, String changeNote, boolean superseded,
                          Map<String, Object> content) {}

    /** LR-002: RLM/26-27/MMB/000001, per tenant and financial year, gap-free. */
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextNumber(long tenantId) {
        TenantService.Tenant t = tenants.tenant(tenantId);
        String fy = Ist.financialYear(clock.instant());
        long n = numbers.next(tenantId, "LR", fy);
        return t.lrPrefix() + "/" + fy + "/" + t.serviceLine() + "/" + String.format("%06d", n);
    }

    /** LR-003: issue v1.0 with the booking. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Lr issue(Booking b, String actor) {
        String no = nextNumber(b.tenantId());
        String token = token();
        long id = db.sql("insert into lr(tenant_id, booking_id, lr_no, current_version, tracking_token) values (?,?,?,'1.0',?) returning id")
                .params(b.tenantId(), b.id(), no, token).query(Long.class).single();
        insertVersion(b, id, no, "1.0", "Issued", actor);
        return new Lr(id, b.id(), no, "1.0", token);
    }

    /** LR-004: a change creates the next version; earlier versions are never touched. */
    @Transactional(propagation = Propagation.MANDATORY)
    public String revise(Booking b, String changeNote, String actor) {
        Lr lr = forBooking(b.id());
        String[] p = lr.currentVersion().split("\\.");
        String next = p[0] + "." + (Integer.parseInt(p[1]) + 1);
        insertVersion(b, lr.id(), lr.lrNo(), next, changeNote, actor);
        db.sql("update lr set current_version = ? where id = ?").params(next, lr.id()).update();
        return next;
    }

    private void insertVersion(Booking b, long lrId, String lrNo, String version, String note, String actor) {
        Instant now = clock.instant();
        Map<String, Object> content = content(b, lrNo, version, now);
        try {
            db.sql("insert into lr_version(tenant_id, lr_id, version, content, change_note, created_by, created_at) values (?,?,?,?::jsonb,?,?,?)")
                    .params(b.tenantId(), lrId, version, json.writeValueAsString(content), note, actor, Db.ts(now)).update();
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** TRK-001: booking link (road and rail). */
    public String bookingUrl(Booking b) { return props.publicBaseUrl() + "/t/b/" + b.trackingToken(); }

    /** TRK-001, LR-007: LR link (road legs only); the LR's QR. */
    public String lrUrl(long bookingId) { return props.publicBaseUrl() + "/t/lr/" + forBooking(bookingId).trackingToken(); }

    private final java.security.SecureRandom random = new java.security.SecureRandom();

    private String token() {
        byte[] x = new byte[18]; // 144 bits (TRK-001)
        random.nextBytes(x);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(x);
    }

    /** LR of an LR-link token, if any (TRK-010). */
    public java.util.Optional<Lr> byToken(String token) {
        return db.sql("select * from lr where tracking_token = ?").param(token).query(LrService::mapLr).optional();
    }

    private static Lr mapLr(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Lr(rs.getLong("id"), rs.getLong("booking_id"), rs.getString("lr_no"), rs.getString("current_version"),
                rs.getString("tracking_token"));
    }

    /** LR-001, LR-006: the document content, frozen at version time. No rail data. */
    Map<String, Object> content(Booking b, String lrNo, String version, Instant at) {
        TenantService.Tenant t = tenants.tenant(b.tenantId());
        TenantService.Settings s = tenants.settings(b.tenantId());
        EwbService.Ewb e = ewbs.forBooking(b.id());
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("lrNo", lrNo);
        c.put("version", version);
        c.put("date", Ist.formatDate(at));
        c.put("tenant", Map.of("name", t.name(), "gstin", t.gstin(), "address", t.address(), "phone", t.phone(), "email", t.email()));
        c.put("consignor", Map.of("name", b.consignorName(), "gstin", b.consignorGstin(), "city", b.consignorCity()));
        c.put("consignee", Map.of("name", b.consigneeName(), "gstin", b.consigneeGstin(), "city", b.consigneeCity()));
        c.put("firstMile", leg(b.consignorCity(), b.originTerminal(), b.fmVehicle(), b.fmDriver(), b.fmDriverMobile()));
        c.put("lastMile", leg(b.destTerminal(), b.consigneeCity(), b.lmVehicle(), b.lmDriver(), b.lmDriverMobile()));
        c.put("ewb", Map.of("no", b.ewbNo(), "validUntil", Ist.formatDateTime(e.expiresAt())));
        c.put("container", Map.of("no", b.containerNo(), "size", b.containerSize(), "seal", b.sealNo(),
                "weightKg", b.grossWeightKg()));
        c.put("invoice", Map.of("no", b.invoiceNo(), "value", Money.inr(b.invoiceValuePaise())));
        c.put("goods", b.goods());
        c.put("packages", b.packages());
        c.put("paymentMode", b.paymentMode());
        c.put("freight", Map.of("road", Money.inr(b.freightFirstMilePaise() + b.freightLastMilePaise()),
                "leg1", Money.inr(b.freightFirstMilePaise()), "leg2", Money.inr(b.freightLastMilePaise())));
        c.put("terms", s.lrTerms());
        c.put("trackingUrl", props.publicBaseUrl() + "/t/lr/" + lrToken(lrNo, b)); // LR-007: the LR link
        return c;
    }

    private String lrToken(String lrNo, Booking b) {
        return db.sql("select tracking_token from lr where tenant_id = ? and lr_no = ?").params(b.tenantId(), lrNo)
                .query(String.class).single();
    }

    private static Map<String, Object> leg(String from, String to, String vehicle, String driver, String mobile) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("from", from);
        m.put("to", to);
        m.put("vehicle", vehicle);
        m.put("driver", driver);
        m.put("mobile", mobile);
        return m;
    }

    public Lr forBooking(long bookingId) {
        return db.sql("select * from lr where booking_id = ?").param(bookingId)
                .query(LrService::mapLr)
                .optional().orElseThrow(() -> ApiException.notFound("LR"));
    }

    /** LR-005: all versions, oldest first; older ones are superseded. */
    public List<Version> versions(long bookingId) {
        Lr lr = forBooking(bookingId);
        return db.sql("select * from lr_version where lr_id = ? order by id").param(lr.id())
                .query((rs, n) -> new Version(rs.getString("version"), Db.instant(rs, "created_at"),
                        rs.getString("created_by"), rs.getString("change_note"),
                        !rs.getString("version").equals(lr.currentVersion()), parse(rs.getString("content"))))
                .list();
    }

    public Version version(long bookingId, String v) {
        return versions(bookingId).stream().filter(x -> x.version().equals(v)).findFirst()
                .orElseThrow(() -> ApiException.notFound("LR version"));
    }

    private Map<String, Object> parse(String s) {
        try {
            return json.readValue(s, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
