package com.freightflow.support;

import com.freightflow.common.AppClock;
import com.freightflow.common.Ist;
import com.freightflow.testsupport.ResetService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Base for API integration tests: the real app on a random port, a real PostgreSQL
 * (Testcontainers), a clean database and a fixed clock before every test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
public abstract class ApiIT {
    /** 16 Dec 2026, 17:40 IST: the prototype's demo "now". */
    public static final Instant T0 = Ist.at(LocalDate.of(2026, 12, 16), 17, 40);
    public static final String PW = ResetService.TEST_PASSWORD;

    @LocalServerPort protected int port;
    @Autowired protected JdbcClient db;
    @Autowired protected AppClock clock;
    @Autowired protected ResetService reset;
    @Autowired protected com.freightflow.ewb.MockGspClient gsp;
    @Autowired protected com.freightflow.rail.MockRailStatusClient railFeed;
    @Autowired protected com.freightflow.web.PublicController publicController;
    private final java.util.concurrent.atomic.AtomicLong seq = new java.util.concurrent.atomic.AtomicLong(1);

    @BeforeEach
    void cleanState() {
        reset.resetToBaseTenants();
        clock.setFixed(T0);
        gsp.reset();
        railFeed.reset();
        publicController.resetLimits();
        afterReset();
    }

    /** Hook for subclasses (e.g. resetting mocks). */
    protected void afterReset() {}

    protected Api anon() { return new Api(port); }

    protected Api neha() { return new Api(port).login("neha", PW); }

    /** Ops staff user of Relink (AUTH-007). */
    protected Api rahul() { return new Api(port).login("rahul", PW); }

    /** User of the second tenant ("acme"), for isolation tests. */
    protected Api ravi() { return new Api(port).login("ravi", PW); }

    /** A fresh 12-digit EWB number that the mock GSP assigns to the tenant. */
    protected String ewbNo() { return String.format("6122%08d", 50000000 + seq.getAndIncrement()); }

    /**
     * Registers an EWB with the mock GSP that is valid for 1 day (expires 17 Dec 2026 23:59 IST) and declares
     * {@code declaredKm}; returns its number.
     */
    protected String shortEwb(int declaredKm) {
        String no = ewbNo();
        java.time.Instant gen = T0.minusSeconds(2400);
        gsp.register(new com.freightflow.ewb.GspClient.EwbInfo(no, gen, com.freightflow.ewb.Validity.expiry(gen, 200),
                declaredKm, "27AAPCR0094M1ZR", "Relink",
                new com.freightflow.ewb.GspClient.Party("Kaveri Agro Exports", "06AAKCK1234L1Z5", "Kundli, HR", "Haryana", "131028"),
                new com.freightflow.ewb.GspClient.Party("Metro Foods", "08AABCM9876N1Z2", "Kota, RJ", "Rajasthan", "324005"),
                "INV/26-27/7788", LocalDate.of(2026, 12, 15), 1_500_000_00L, "Basmati rice", "1006", 400));
        return no;
    }

    /** Books a given EWB (and optionally a given container) and returns the booking id. */
    protected long bookEwb(Api a, String ewb, String container) {
        return expectOk(a.post("/api/v1/bookings", bookingBody(ewb, container == null ? containerNo() : container)))
                .at("/booking/id").asLong();
    }

    /** A fresh valid ISO 6346 container number. */
    protected String containerNo() {
        return com.freightflow.booking.ContainerNo.withCheckDigit(String.format("TGHU%06d", 100000 + seq.getAndIncrement()));
    }

    protected java.util.Map<String, Object> bookingBody(String ewb, String container) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("ewbNo", ewb);
        m.put("containerNo", container);
        m.put("containerSize", "40");
        m.put("sealNo", "RL4455667");
        m.put("grossWeightTonnes", 18.5);
        m.put("originTerminal", "DLIB");
        m.put("destTerminal", "MLGC");
        m.put("paymentMode", "PAID");
        m.put("freightFirstMile", 6700);
        m.put("freightRail", 23800);
        m.put("freightLastMile", 6800);
        m.put("vehicle", "HR55AB1234");
        m.put("driver", "Ramesh Yadav");
        m.put("driverMobile", "9876543210");
        return m;
    }

    /** Creates a booking through the API and returns its id. */
    protected long book(Api a) {
        Api.Res r = a.post("/api/v1/bookings", bookingBody(ewbNo(), containerNo()));
        if (r.status() != 201) throw new IllegalStateException("booking failed: " + r.status() + " " + r.body());
        return r.at("/booking/id").asLong();
    }

    /** Booking at the origin terminal (gate-in done). */
    protected long bookAtTerminal(Api a) {
        long id = book(a);
        expectOk(a.post("/api/v1/bookings/" + id + "/gate-in", java.util.Map.of()));
        return id;
    }

    /** Booking on rail with the given RR/FNR. */
    protected long bookOnRail(Api a, String rr, String fnr) {
        long id = bookAtTerminal(a);
        expectOk(a.put("/api/v1/bookings/" + id + "/rail", java.util.Map.of("rrNo", rr, "fnr", fnr)));
        return id;
    }

    /** Booking at the destination terminal: on rail, then the mock feed runs it in (30 h). */
    protected long bookArrived(Api a, String rr, String fnr) {
        long id = bookOnRail(a, rr, fnr);
        clock.advance(java.time.Duration.ofHours(30));
        expectOk(a.post("/api/v1/bookings/" + id + "/rail/events",
                java.util.Map.of("station", "MLGC", "event", "Arrived", "at", clock.instant().toString())));
        return id;
    }

    protected static Api.Res expectOk(Api.Res r) {
        if (r.status() >= 300) throw new IllegalStateException("expected success: " + r.status() + " " + r.body());
        return r;
    }

    protected int count(String sql, Object... params) {
        return db.sql(sql).params(params).query(Integer.class).single();
    }
}
