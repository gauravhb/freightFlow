package com.freightflow.ewb;

import com.freightflow.common.AppClock;
import com.freightflow.common.RouteCatalog;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mock GSP. Deterministic EWB data generated from the number, and controllable failures for
 * tests and demos. Demo numbers (docs/specs/ewb.md): 612225031188 assigned to the tenant,
 * 612225034410 names another transporter. Numbers starting 0000 do not exist.
 */
@Component
public class MockGspClient implements GspClient {
    public static final String OTHER_TRANSPORTER_GSTIN = "24AAACT7754K1Z2";
    public static final String OTHER_TRANSPORTER_NAME = "Trident Freight Carriers";

    public enum Op { FETCH, PARTB, EXTEND }

    /** TRANSIENT = timeout/5xx; REJECT = business rejection. */
    public enum Failure { TRANSIENT, REJECT }

    private record Planned(Failure kind, int remaining, String matchEwb) {}

    private final AppClock clock;
    private final Map<String, EwbInfo> registered = new ConcurrentHashMap<>();
    private final Map<Op, Deque<Planned>> failures = new ConcurrentHashMap<>();
    private final Map<Op, Integer> calls = new ConcurrentHashMap<>();
    private final Set<String> otherTransporter = ConcurrentHashMap.newKeySet();

    private static final String[] CONSIGNORS = {"Shree Ganesh Polymers", "Kaveri Agro Exports", "Mehta Auto Components",
            "Sunrise Textiles", "Indus Ceramics", "Malabar Spice Traders", "Arihant Steel Tubes", "Navkar Granite",
            "Bharat Machine Tools", "Orient Rice Mills"};
    private static final String[] CONSIGNEES = {"Northern Yarn Mills", "Prakash Distributors", "Capital Auto Parts",
            "Deccan Tiles Depot", "Metro Foods", "Om Industrial Supplies", "Lakshmi Textiles", "Trident Trading Co",
            "Sai Traders", "Royal Builders Mart"};
    private static final String[] GOODS = {"PVC resin", "Auto components", "Ceramic tiles", "Basmati rice",
            "Machinery parts", "Cotton yarn", "Steel pipes", "Granite slabs", "Packaged spices", "Cotton bales"};
    private static final String[][] CITIES = {{"Kundli, HR", "06", "Kota, RJ", "08"}, {"Godavari, GJ", "24", "Ludhiana, PB", "03"},
            {"Navi Mumbai, MH", "27", "Okhla, DL", "07"}, {"Mundra, GJ", "24", "Greater Noida, UP", "09"},
            {"Jaipur, RJ", "08", "Navi Mumbai, MH", "27"}, {"Hosur, TN", "33", "Chennai, TN", "33"}};
    private static final int[] DISTANCES = {644, 1400, 1438, 1280, 1210, 400};

    public MockGspClient(AppClock clock) {
        this.clock = clock;
        reset();
    }

    // ----- control (tests, e2e, demo seed) -----

    public synchronized void reset() {
        registered.clear();
        failures.clear();
        calls.clear();
        otherTransporter.clear();
        otherTransporter.add("612225034410");
    }

    public void register(EwbInfo info) { registered.put(info.ewbNo(), info); }

    public void markOtherTransporter(String ewbNo) { otherTransporter.add(ewbNo); }

    /** The next {@code times} calls of {@code op} fail (optionally only for one EWB). */
    public synchronized void failNext(Op op, Failure kind, int times, String onlyEwb) {
        failures.computeIfAbsent(op, k -> new ArrayDeque<>()).addLast(new Planned(kind, times, onlyEwb));
    }

    public void failNext(Op op, Failure kind, int times) { failNext(op, kind, times, null); }

    public int calls(Op op) { return calls.getOrDefault(op, 0); }

    private synchronized void maybeFail(Op op, String ewbNo) {
        calls.merge(op, 1, Integer::sum);
        Deque<Planned> q = failures.get(op);
        if (q == null) return;
        for (Iterator<Planned> it = q.iterator(); it.hasNext(); ) {
            Planned p = it.next();
            if (p.matchEwb() != null && !p.matchEwb().equals(ewbNo)) continue;
            it.remove();
            if (p.remaining() > 1) q.addFirst(new Planned(p.kind(), p.remaining() - 1, p.matchEwb()));
            if (p.kind() == Failure.TRANSIENT)
                throw new GspException("GSP_UNAVAILABLE", "GSP did not respond (timeout).", true);
            throw new GspException(op == Op.EXTEND ? "EWB_EXT_REJECTED" : "PARTB_REJECTED",
                    op == Op.EXTEND ? "Portal rejected the extension: validity cannot be extended for this e-Way Bill."
                            : "Portal rejected the Part B update: vehicle number format is not valid.", false);
        }
    }

    // ----- GspClient -----

    @Override
    public EwbInfo fetch(String tenantGstin, String ewbNo) {
        maybeFail(Op.FETCH, ewbNo);
        if (ewbNo.startsWith("0000")) throw new GspException("EWB_NOT_FOUND", "No e-Way Bill found with this number.", false);
        EwbInfo known = registered.get(ewbNo);
        if (known != null) return known;
        Random r = new Random(Long.parseLong(ewbNo));
        int route = r.nextInt(CITIES.length);
        Instant gen = clock.instant().minus(Duration.ofMinutes(40));
        int km = DISTANCES[route];
        boolean other = otherTransporter.contains(ewbNo);
        String[] c = CITIES[route];
        return new EwbInfo(ewbNo, gen, Validity.expiry(gen, km), km,
                other ? OTHER_TRANSPORTER_GSTIN : tenantGstin, other ? OTHER_TRANSPORTER_NAME : "Tenant",
                new Party(CONSIGNORS[r.nextInt(CONSIGNORS.length)], gstin(c[1], r), c[0]),
                new Party(CONSIGNEES[r.nextInt(CONSIGNEES.length)], gstin(c[3], r), c[2]),
                "INV/26-27/" + (1000 + r.nextInt(9000)), gen.atZone(com.freightflow.common.Ist.ZONE).toLocalDate().minusDays(1),
                (8 + r.nextInt(32)) * 100_000L * 100, GOODS[r.nextInt(GOODS.length)], String.valueOf(3900 + r.nextInt(5000)),
                20 + r.nextInt(400));
    }

    private static String gstin(String state, Random r) {
        String L = "ABCDEFGHJKLMNPQRSTUVWXYZ";
        StringBuilder sb = new StringBuilder(state).append("AA");
        for (int i = 0; i < 3; i++) sb.append(L.charAt(r.nextInt(L.length())));
        sb.append(String.format("%04d", r.nextInt(10000))).append(L.charAt(r.nextInt(L.length()))).append("1Z")
                .append(r.nextInt(10));
        return sb.toString();
    }

    @Override
    public String updatePartB(String tenantGstin, PartBRequest req) {
        maybeFail(Op.PARTB, req.ewbNo());
        return "PB" + Math.abs((req.ewbNo() + req.ref()).hashCode() % 100_000_000);
    }

    @Override
    public ExtendResult extend(String tenantGstin, ExtendRequest req) {
        maybeFail(Op.EXTEND, req.ewbNo());
        return new ExtendResult(req.newValidUntil(), "EXT" + Math.abs((req.ewbNo() + req.newValidUntil()).hashCode() % 100_000_000));
    }

    /** Known terminal routes, so demo EWBs line up with a terminal pair. */
    public static List<RouteCatalog.Route> demoRoutes() {
        return List.of(RouteCatalog.route("DLIB", "MLGC", 0), RouteCatalog.route("ICD Khodiyar", "ICD Ludhiana", 0));
    }
}
