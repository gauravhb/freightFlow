package com.freightflow.testsupport;

import com.freightflow.booking.BookingService;
import com.freightflow.booking.ContainerNo;
import com.freightflow.common.AppClock;
import com.freightflow.common.Ist;
import com.freightflow.ewb.EwbService;
import com.freightflow.ewb.GspClient;
import com.freightflow.ewb.MockGspClient;
import com.freightflow.ewb.Validity;
import com.freightflow.extension.ExtensionService;
import com.freightflow.location.LocationService;
import com.freightflow.rail.RailService;
import com.freightflow.tenancy.TenantService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Demo data for the e2e profile: the prototype's 26 containers, created and moved through the real services while
 * the clock runs from 25 Nov to {@link #T0} (16 Dec 2026, 17:40 IST). Auto-extend, Part B retries, the rail feed and
 * the 21:00 snapshot run on the way, so every screen shows what production would have stored.
 */
@Service
public class DemoSeeder {
    public static final Instant T0 = Ist.at(LocalDate.of(2026, 12, 16), 17, 40);
    static final String ACTOR = "Neha Kulkarni";

    private record Leg(String o, String d, String oc, String dc, String os, String ds, int fm, int rail, int lm) {}

    /** State and PIN of the demo cities (EXT-012). */
    private static final Map<String, String[]> CITY = Map.of(
            "Kundli, HR", new String[]{"Haryana", "131028"}, "Kota, RJ", new String[]{"Rajasthan", "324005"},
            "Godavari, GJ", new String[]{"Gujarat", "382210"}, "Ludhiana, PB", new String[]{"Punjab", "141003"},
            "Navi Mumbai, MH", new String[]{"Maharashtra", "400703"}, "Okhla, DL", new String[]{"Delhi", "110020"},
            "Mundra, GJ", new String[]{"Gujarat", "370421"}, "Greater Noida, UP", new String[]{"Uttar Pradesh", "201310"},
            "Jaipur, RJ", new String[]{"Rajasthan", "302001"}, "Hosur, TN", new String[]{"Tamil Nadu", "635109"});

    private static GspClient.Party party(String name, String gstin, String city) {
        String[] sp = CITY.getOrDefault(city, new String[]{"", ""});
        if (city.equals("Chennai, TN")) sp = new String[]{"Tamil Nadu", "600001"};
        return new GspClient.Party(name, gstin, city, sp[0], sp[1]);
    }

    private static final Map<String, Leg> R = Map.of(
            "A", new Leg("DLIB", "MLGC", "Kundli, HR", "Kota, RJ", "HR", "RJ", 38, 564, 42),
            "B", new Leg("ICD Khodiyar", "ICD Ludhiana", "Godavari, GJ", "Ludhiana, PB", "GJ", "PB", 52, 1300, 48),
            "C", new Leg("JNPT (Nhava Sheva)", "ICD Tughlakabad", "Navi Mumbai, MH", "Okhla, DL", "MH", "DL", 22, 1390, 26),
            "D", new Leg("Mundra Port", "ICD Dadri", "Mundra, GJ", "Greater Noida, UP", "GJ", "UP", 16, 1230, 34),
            "E", new Leg("ICD Kanakpura", "JNPT (Nhava Sheva)", "Jaipur, RJ", "Navi Mumbai, MH", "RJ", "MH", 36, 1150, 24),
            "F", new Leg("ICD Whitefield", "Chennai Port", "Hosur, TN", "Chennai, TN", "TN", "TN", 44, 340, 16));
    private static final Map<String, String> STATE_CODE = Map.of("HR", "06", "GJ", "24", "MH", "27", "UP", "09", "RJ", "08",
            "TN", "33", "PB", "03", "DL", "07");

    /** One planned container. Times are IST "month, day, hour, minute"; null = does not happen before T0. */
    private record Spec(String route, String stage, Instant created, Instant gateIn, String rake, Integer etaHours,
                        Instant arrive, Instant gateOut, Instant deliver, boolean failExtension, boolean partBGap,
                        boolean hero) {}

    private static Instant t(int month, int day, int h, int m) { return Ist.at(LocalDate.of(2026, month, day), h, m); }

    private static Spec s(String r, String st, Instant c, Instant gi, String rk, Integer eh, Instant arr, Instant go, Instant del) {
        return new Spec(r, st, c, gi, rk, eh, arr, go, del, false, false, false);
    }

    private static final List<Spec> SPECS = List.of(
            s("A", "terminal", t(12, 14, 9, 10), t(12, 15, 8, 30), null, null, null, null, null),
            s("A", "terminal", t(12, 14, 11, 45), t(12, 15, 10, 5), null, null, null, null, null),
            s("A", "terminal", t(12, 15, 7, 20), t(12, 15, 16, 40), null, null, null, null, null),
            new Spec("A", "terminal", t(12, 12, 15, 0), t(12, 14, 19, 10), null, null, null, null, null, true, false, false),
            s("A", "terminal", t(12, 15, 9, 0), t(12, 16, 6, 15), null, null, null, null, null),
            s("A", "terminal", t(12, 15, 13, 30), t(12, 16, 9, 50), null, null, null, null, null),
            s("D", "terminal", t(12, 12, 10, 0), t(12, 13, 11, 0), null, null, null, null, null),
            s("E", "terminal", t(12, 10, 9, 0), t(12, 11, 14, 0), null, null, null, null, null),
            s("F", "terminal", t(12, 16, 8, 0), t(12, 16, 13, 20), null, null, null, null, null),
            s("B", "rail", t(12, 11, 10, 0), t(12, 12, 9, 0), "B", 8, null, null, null),
            s("B", "rail", t(12, 9, 12, 0), t(12, 10, 11, 0), "B", 8, null, null, null),
            new Spec("C", "rail", t(12, 12, 8, 0), t(12, 12, 18, 0), "C", 20, null, null, null, false, true, false),
            s("C", "rail", t(12, 12, 9, 30), t(12, 12, 20, 0), "C", 20, null, null, null),
            s("D", "rail", t(12, 13, 7, 0), t(12, 13, 15, 0), "D", 30, null, null, null),
            s("F", "arrived", t(12, 13, 4, 0), t(12, 13, 6, 0), "F", null, t(12, 14, 8, 0), null, null),
            s("E", "arrived", t(12, 9, 9, 0), t(12, 9, 18, 0), "E", null, t(12, 16, 5, 30), null, null),
            s("C", "arrived", t(12, 10, 9, 0), t(12, 10, 20, 0), "C2", null, t(12, 16, 11, 10), null, null),
            s("B", "road1", t(12, 16, 10, 30), null, null, null, null, null, null),
            s("D", "road1", t(12, 16, 13, 15), null, null, null, null, null, null),
            s("C", "road1", t(12, 16, 15, 5), null, null, null, null, null, null),
            s("F", "road2", t(12, 12, 9, 0), t(12, 12, 16, 0), "F0", null, t(12, 13, 19, 0), t(12, 13, 22, 0), null),
            s("B", "road2", t(12, 8, 9, 0), t(12, 8, 16, 0), "B0", null, t(12, 15, 22, 0), t(12, 16, 9, 40), null),
            s("D", "road2", t(12, 10, 9, 0), t(12, 10, 17, 0), "D0", null, t(12, 15, 6, 0), t(12, 16, 14, 0), null),
            s("C", "delivered", t(12, 2, 9, 0), t(12, 2, 18, 0), "C0", null, t(12, 8, 6, 0), t(12, 8, 10, 0), t(12, 8, 16, 30)),
            s("E", "delivered", t(12, 4, 9, 0), t(12, 4, 19, 0), "E0", null, t(12, 10, 7, 0), t(12, 10, 11, 0), t(12, 10, 17, 0)),
            new Spec("B", "delivered", t(11, 25, 10, 15), t(11, 26, 9, 0), "H0", null, t(12, 6, 14, 0), t(12, 7, 10, 0),
                    t(12, 7, 17, 30), false, false, true));

    private static final String[] CONSIGNORS = {"Shree Ganesh Polymers", "Kaveri Agro Exports", "Mehta Auto Components",
            "Sunrise Textiles", "Indus Ceramics", "Malabar Spice Traders", "Arihant Steel Tubes", "Navkar Granite",
            "Bharat Machine Tools", "Orient Rice Mills"};
    private static final String[] CONSIGNEES = {"Northern Yarn Mills", "Prakash Distributors", "Capital Auto Parts",
            "Deccan Tiles Depot", "Metro Foods", "Om Industrial Supplies", "Lakshmi Textiles", "Trident Trading Co",
            "Sai Traders", "Royal Builders Mart"};
    private static final String[] GOODS = {"PVC resin", "Auto components", "Ceramic tiles", "Basmati rice",
            "Machinery parts", "Cotton yarn", "Steel pipes", "Granite slabs", "Packaged spices", "Cotton bales"};
    private static final String[] DRIVERS = {"Ramesh Yadav", "Sukhwinder Singh", "Mohd. Irfan", "Rajesh Patel",
            "Kuldeep Kumar", "Anil Jadhav", "Suresh Gowda", "Harpreet Singh", "Vinod Meena", "Manoj Tiwari",
            "Prakash Naik", "Baljeet Singh"};
    private static final String[] PREFIX = {"TGHU", "MSKU", "CMAU", "TCLU", "HLXU", "BMOU", "FCIU", "SEGU", "TRHU", "CAIU",
            "GESU", "OOLU"};
    private static final String LETTERS = "ABCDEFGHJKLMNPRSTUVWXYZ";

    private final JdbcClient db;
    private final AppClock clock;
    private final MockGspClient gsp;
    private final BookingService bookings;
    private final RailService rail;
    private final EwbService ewbs;
    private final ExtensionService extensions;
    private final LocationService locations;
    private final TenantService tenants;

    public DemoSeeder(JdbcClient db, AppClock clock, MockGspClient gsp, BookingService bookings,
                      RailService rail, EwbService ewbs, ExtensionService extensions, LocationService locations,
                      TenantService tenants) {
        this.db = db;
        this.clock = clock;
        this.gsp = gsp;
        this.bookings = bookings;
        this.rail = rail;
        this.ewbs = ewbs;
        this.extensions = extensions;
        this.locations = locations;
        this.tenants = tenants;
    }

    private interface Step { void run(); }

    private record Planned(Instant at, int order, Step step) {}

    /** Runs the whole timeline. Expects an empty Relink tenant; leaves the clock fixed at T0. */
    public int seed() {
        long tenant = db.sql("select id from tenant where code = 'relink'").query(Long.class).single();
        String gstin = tenants.tenant(tenant).gstin();
        Random rnd = new Random(11);
        Map<Integer, Long> ids = new HashMap<>();
        Map<String, String[]> rakes = new HashMap<>();
        Map<String, Instant> rakeLink = new HashMap<>();
        List<Planned> plan = new ArrayList<>();

        for (int i = 0; i < SPECS.size(); i++) {
            Spec sp = SPECS.get(i);
            Leg r = R.get(sp.route());
            int idx = i;
            int km = r.fm() + r.rail() + r.lm();
            String ewbNo = sp.hero() ? "612225030971" : "61" + digits(rnd, 10);
            Instant gen = sp.created().minus(Duration.ofMinutes(40));
            var consignor = sp.hero() ? party("ASR Cotton", "24AAKFA5512J1Z3", r.oc())
                    : party(pick(rnd, CONSIGNORS), gstinFor(rnd, r.os()), r.oc());
            var consignee = sp.hero() ? party("Vardhman Spinning", "03AABCV2211K1Z9", r.dc())
                    : party(pick(rnd, CONSIGNEES), gstinFor(rnd, r.ds()), r.dc());
            gsp.register(new GspClient.EwbInfo(ewbNo, gen, Validity.expiry(gen, km), km, gstin, "Tenant", consignor, consignee,
                    "INV/26-27/" + digits(rnd, 4), Ist.date(gen).minusDays(1), (8 + rnd.nextInt(32)) * 100_000L * 100,
                    sp.hero() ? "Cotton bales" : pick(rnd, GOODS), String.valueOf(3900 + rnd.nextInt(5000)),
                    sp.hero() ? 96 : 20 + rnd.nextInt(400)));
            if (sp.failExtension()) gsp.failNext(MockGspClient.Op.EXTEND, MockGspClient.Failure.REJECT, 1, ewbNo);

            String container = ContainerNo.withCheckDigit(pick(rnd, PREFIX) + digits(rnd, 6));
            String size = rnd.nextDouble() < .65 ? "40" : "20";
            String seal = letters(rnd, 2) + digits(rnd, 7);
            double wt = Math.round((14 + rnd.nextDouble() * 12) * 10) / 10.0;
            String pay = pick(rnd, new String[]{"PAID", "TO PAY", "BILLING"});
            String truck1 = truck(rnd, r.os()), driver1 = pick(rnd, DRIVERS), mob1 = "9" + digits(rnd, 9);
            String truck2 = truck(rnd, r.ds()), driver2 = pick(rnd, DRIVERS), mob2 = "9" + digits(rnd, 9);
            long fm = Math.round((r.fm() * 85 + 3500) / 100.0) * 100, rl = Math.round((r.rail() * 28 + 8000) / 100.0) * 100,
                    lm = Math.round((r.lm() * 90 + 3000) / 100.0) * 100;

            plan.add(new Planned(sp.created(), 0, () -> ids.put(idx, bookings.create(tenant, new BookingService.NewBooking(
                    ewbNo, container, size, seal, wt, r.o(), r.d(), pay, fm, rl, lm, truck1, driver1, mob1), ACTOR).id())));
            if (sp.gateIn() != null)
                plan.add(new Planned(sp.gateIn(), 1, () -> bookings.gateIn(tenant, ids.get(idx), ACTOR)));
            if (sp.rake() != null) {
                rakes.computeIfAbsent(sp.rake(), k -> new String[]{"282" + digits(rnd, 6), "2612" + digits(rnd, 7)});
                double railHours = r.rail() / 28.0 + 6;
                Instant link = sp.arrive() != null ? sp.arrive().minusSeconds((long) (railHours * 3600))
                        : T0.plusSeconds((long) ((sp.etaHours() - railHours) * 3600));
                Instant shared = rakeLink.merge(sp.rake(), link, (a, b) -> a);
                Instant at = shared.isBefore(sp.gateIn().plusSeconds(600)) ? sp.gateIn().plusSeconds(600) : shared;
                String[] rr = rakes.get(sp.rake());
                plan.add(new Planned(at, 2, () -> {
                    if (sp.partBGap()) gsp.failNext(MockGspClient.Op.PARTB, MockGspClient.Failure.REJECT, 1, ewbNo);
                    rail.link(tenant, ids.get(idx), rr[0], rr[1], ACTOR);
                }));
            }
            if (sp.gateOut() != null)
                plan.add(new Planned(sp.gateOut(), 3, () -> bookings.lastMile(tenant, ids.get(idx),
                        new BookingService.LastMile(truck2, driver2, mob2), ACTOR)));
            if (sp.deliver() != null)
                plan.add(new Planned(sp.deliver(), 4, () -> bookings.pod(tenant, ids.get(idx),
                        new BookingService.Pod(sp.hero() ? "Vardhman Spinning gate" : "Consignee store", null), ACTOR)));
        }

        // The jobs, every 30 minutes, as production would run them.
        Instant start = SPECS.stream().map(Spec::created).min(Comparator.naturalOrder()).orElseThrow().minus(Duration.ofHours(1));
        for (Instant x = start; !x.isAfter(T0); x = x.plus(Duration.ofMinutes(30)))
            plan.add(new Planned(x, 9, () -> {
                rail.pollRunning();
                ewbs.retryDue();
                extensions.runEngine();
                locations.runSnapshot();
            }));
        plan.sort(Comparator.comparing(Planned::at).thenComparingInt(Planned::order));
        for (Planned p : plan) {
            if (p.at().isAfter(T0)) continue;
            clock.setFixed(p.at());
            p.step().run();
        }
        clock.setFixed(T0);
        return ids.size();
    }

    private static String pick(Random r, String[] a) { return a[r.nextInt(a.length)]; }

    private static String digits(Random r, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) s.append(r.nextInt(10));
        return s.toString();
    }

    private static String letters(Random r, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) s.append(LETTERS.charAt(r.nextInt(LETTERS.length())));
        return s.toString();
    }

    private static String truck(Random r, String state) { return state + (10 + r.nextInt(30)) + letters(r, 2) + digits(r, 4); }

    private static String gstinFor(Random r, String state) {
        return STATE_CODE.getOrDefault(state, "27") + "AA" + letters(r, 3) + digits(r, 4) + letters(r, 1) + "1Z" + digits(r, 1);
    }
}
