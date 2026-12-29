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

    public enum Op { FETCH, PARTB, EXTEND, RRALERT }

    /** TRANSIENT = timeout/5xx; REJECT = business rejection; ALERT = RR portal alert on the next read-back. */
    public enum Failure { TRANSIENT, REJECT, ALERT }

    private record Planned(Failure kind, int remaining, String matchEwb) {}

    private final AppClock clock;
    private final Map<String, EwbInfo> registered = new ConcurrentHashMap<>();
    private final Map<Op, Deque<Planned>> failures = new ConcurrentHashMap<>();
    private final Map<Op, Integer> calls = new ConcurrentHashMap<>();
    private final Set<String> otherTransporter = ConcurrentHashMap.newKeySet();
    private final Map<String, String> lastRailDoc = new ConcurrentHashMap<>();
    private final Map<String, Integer> alertsPlanned = new ConcurrentHashMap<>();
    /** Requests received, newest last (tests assert on what the portal would see). */
    private final List<Object> requests = Collections.synchronizedList(new ArrayList<>());

    private static final String[] CONSIGNORS = {"Shree Ganesh Polymers", "Kaveri Agro Exports", "Mehta Auto Components",
            "Sunrise Textiles", "Indus Ceramics", "Malabar Spice Traders", "Arihant Steel Tubes", "Navkar Granite",
            "Bharat Machine Tools", "Orient Rice Mills"};
    private static final String[] CONSIGNEES = {"Northern Yarn Mills", "Prakash Distributors", "Capital Auto Parts",
            "Deccan Tiles Depot", "Metro Foods", "Om Industrial Supplies", "Lakshmi Textiles", "Trident Trading Co",
            "Sai Traders", "Royal Builders Mart"};
    private static final String[] GOODS = {"PVC resin", "Auto components", "Ceramic tiles", "Basmati rice",
            "Machinery parts", "Cotton yarn", "Steel pipes", "Granite slabs", "Packaged spices", "Cotton bales"};
    /** city, GST state code, state, PIN for consignor then consignee. */
    private static final String[][] CITIES = {
            {"Kundli, HR", "06", "Haryana", "131028", "Kota, RJ", "08", "Rajasthan", "324005"},
            {"Godavari, GJ", "24", "Gujarat", "382210", "Ludhiana, PB", "03", "Punjab", "141003"},
            {"Navi Mumbai, MH", "27", "Maharashtra", "400703", "Okhla, DL", "07", "Delhi", "110020"},
            {"Mundra, GJ", "24", "Gujarat", "370421", "Greater Noida, UP", "09", "Uttar Pradesh", "201310"},
            {"Jaipur, RJ", "08", "Rajasthan", "302001", "Navi Mumbai, MH", "27", "Maharashtra", "400703"},
            {"Hosur, TN", "33", "Tamil Nadu", "635109", "Chennai, TN", "33", "Tamil Nadu", "600001"}};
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
        lastRailDoc.clear();
        alertsPlanned.clear();
        requests.clear();
    }

    public void register(EwbInfo info) { registered.put(info.ewbNo(), info); }

    public void markOtherTransporter(String ewbNo) { otherTransporter.add(ewbNo); }

    /** The next {@code times} calls of {@code op} fail (optionally only for one EWB). */
    public synchronized void failNext(Op op, Failure kind, int times, String onlyEwb) {
        failures.computeIfAbsent(op, k -> new ArrayDeque<>()).addLast(new Planned(kind, times, onlyEwb));
    }

    public void failNext(Op op, Failure kind, int times) { failNext(op, kind, times, null); }

    /** EWB-012: the next RR read-back for this EWB (or any EWB when null) returns an alert. */
    public void alertNext(String ewbNo) { alertsPlanned.merge(ewbNo == null ? "*" : ewbNo, 1, Integer::sum); }

    public List<Object> requests() { synchronized (requests) { return List.copyOf(requests); } }

    public <T> List<T> requests(Class<T> type) { return requests().stream().filter(type::isInstance).map(type::cast).toList(); }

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
                new Party(CONSIGNORS[r.nextInt(CONSIGNORS.length)], gstin(c[1], r), c[0], c[2], c[3]),
                new Party(CONSIGNEES[r.nextInt(CONSIGNEES.length)], gstin(c[5], r), c[4], c[6], c[7]),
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
        requests.add(req);
        if ("RAIL".equals(req.mode())) lastRailDoc.put(req.ewbNo(), req.ref()); else lastRailDoc.remove(req.ewbNo());
        return "PB" + Math.abs((req.ewbNo() + req.ref()).hashCode() % 100_000_000);
    }

    @Override
    public ExtendResult extend(String tenantGstin, ExtendRequest req) {
        maybeFail(Op.EXTEND, req.ewbNo());
        requests.add(req);
        return new ExtendResult(req.newValidUntil(), "EXT" + Math.abs((req.ewbNo() + req.newValidUntil()).hashCode() % 100_000_000));
    }

    /** Alert when scripted, or when the filed rail document does not have the FOIS shape (portal error 394). */
    @Override
    public RrAlert rrAlert(String tenantGstin, String ewbNo) {
        maybeFail(Op.RRALERT, ewbNo);
        String doc = lastRailDoc.get(ewbNo);
        if (doc == null) return null;
        for (String k : new String[]{ewbNo, "*"}) {
            Integer n = alertsPlanned.get(k);
            if (n != null && n > 0) {
                if (n == 1) alertsPlanned.remove(k); else alertsPlanned.put(k, n - 1);
                return new RrAlert("823", "RR number " + doc + " could not be validated with FOIS for this route.");
            }
        }
        if (!RrDocNo.looksValidFois(doc)) return new RrAlert("394", "RR number " + doc + " is not in the expected format.");
        return null;
    }

    /** Known terminal routes, so demo EWBs line up with a terminal pair. */
    public static List<RouteCatalog.Route> demoRoutes() {
        return List.of(RouteCatalog.route("DLIB", "MLGC", 0), RouteCatalog.route("ICD Khodiyar", "ICD Ludhiana", 0));
    }
}
