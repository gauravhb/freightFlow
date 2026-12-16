package com.freightflow.common;

import java.util.List;
import java.util.Map;

/**
 * Terminals and known terminal-to-terminal routes (from the prototype). Used for leg distances
 * and by the mock rail feed for intermediate stations. Unknown pairs get a generic split.
 */
public final class RouteCatalog {
    private RouteCatalog() {}

    public static final List<String> TERMINALS = List.of("DLIB", "MLGC", "ICD Khodiyar", "ICD Ludhiana",
            "JNPT (Nhava Sheva)", "ICD Tughlakabad", "Mundra Port", "ICD Dadri", "ICD Kanakpura", "ICD Whitefield",
            "Chennai Port");

    public record Route(String origin, String dest, int firstMileKm, int railKm, int lastMileKm, List<String> stations) {}

    private static final Map<String, Route> ROUTES = Map.of(
            "DLIB|MLGC", new Route("DLIB", "MLGC", 38, 564, 42, List.of("Palwal", "Mathura Jn", "Gangapur City")),
            "ICD Khodiyar|ICD Ludhiana", new Route("ICD Khodiyar", "ICD Ludhiana", 52, 1300, 48, List.of("Palanpur", "Ajmer", "Rewari", "Hisar")),
            "JNPT (Nhava Sheva)|ICD Tughlakabad", new Route("JNPT (Nhava Sheva)", "ICD Tughlakabad", 22, 1390, 26, List.of("Vasai Road", "Vadodara", "Ratlam", "Kota")),
            "Mundra Port|ICD Dadri", new Route("Mundra Port", "ICD Dadri", 16, 1230, 34, List.of("Gandhidham", "Palanpur", "Ajmer", "Rewari")),
            "ICD Kanakpura|JNPT (Nhava Sheva)", new Route("ICD Kanakpura", "JNPT (Nhava Sheva)", 36, 1150, 24, List.of("Ajmer", "Ratlam", "Vadodara", "Vasai Road")),
            "ICD Whitefield|Chennai Port", new Route("ICD Whitefield", "Chennai Port", 44, 340, 16, List.of("Bangarapet", "Jolarpettai", "Arakkonam")));

    public static boolean isTerminal(String t) { return TERMINALS.contains(t); }

    /** Known route, or a generic split of the EWB distance (5% / 90% / 5%). */
    public static Route route(String origin, String dest, int ewbDistanceKm) {
        Route r = ROUTES.get(origin + "|" + dest);
        if (r != null) return r;
        int fm = Math.max(10, Math.round(ewbDistanceKm * 0.05f));
        int lm = fm;
        int rail = Math.max(50, ewbDistanceKm - fm - lm);
        return new Route(origin, dest, fm, rail, lm, List.of("Junction A", "Junction B"));
    }
}
