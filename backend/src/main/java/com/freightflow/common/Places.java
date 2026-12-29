package com.freightflow.common;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Place catalog: railway station code, state and PIN of terminals and route stations (LOC-001, EWB-011, EXT-012).
 * Station codes, states and PINs are placeholders until Relink confirms its terminal master.
 */
public final class Places {
    private Places() {}

    /** A place with its state and 6-digit PIN; {@code code} is the railway station code (terminals only). */
    public record Place(String name, String code, String state, String pin) {
        public boolean hasPin() { return pin != null && pin.matches("\\d{6}"); }
    }

    private static final Map<String, Place> BY_NAME = Map.ofEntries(
            e("DLIB", "DLIB", "Haryana", "131028"),
            e("MLGC", "MLGC", "Rajasthan", "324005"),
            e("ICD Khodiyar", "KHDB", "Gujarat", "382421"),
            e("ICD Ludhiana", "LDHD", "Punjab", "141010"),
            e("JNPT (Nhava Sheva)", "JNPT", "Maharashtra", "400707"),
            e("ICD Tughlakabad", "TKD", "Delhi", "110020"),
            e("Mundra Port", "MUPT", "Gujarat", "370421"),
            e("ICD Dadri", "DER", "Uttar Pradesh", "201311"),
            e("ICD Kanakpura", "KKPR", "Rajasthan", "302012"),
            e("ICD Whitefield", "WFD", "Karnataka", "560066"),
            e("Chennai Port", "MSPT", "Tamil Nadu", "600001"),
            // route stations (RouteCatalog)
            e("Palwal", "", "Haryana", "121102"),
            e("Mathura Jn", "", "Uttar Pradesh", "281001"),
            e("Gangapur City", "", "Rajasthan", "322201"),
            e("Palanpur", "", "Gujarat", "385001"),
            e("Ajmer", "", "Rajasthan", "305001"),
            e("Rewari", "", "Haryana", "123401"),
            e("Hisar", "", "Haryana", "125001"),
            e("Vasai Road", "", "Maharashtra", "401202"),
            e("Vadodara", "", "Gujarat", "390002"),
            e("Ratlam", "", "Madhya Pradesh", "457001"),
            e("Kota", "", "Rajasthan", "324001"),
            e("Gandhidham", "", "Gujarat", "370201"),
            e("Bangarapet", "", "Karnataka", "563114"),
            e("Jolarpettai", "", "Tamil Nadu", "635851"),
            e("Arakkonam", "", "Tamil Nadu", "631001"));

    /** States and union territories, for manual location entry. */
    public static final List<String> STATES = List.of("Andhra Pradesh", "Arunachal Pradesh", "Assam", "Bihar",
            "Chhattisgarh", "Goa", "Gujarat", "Haryana", "Himachal Pradesh", "Jharkhand", "Karnataka", "Kerala",
            "Madhya Pradesh", "Maharashtra", "Manipur", "Meghalaya", "Mizoram", "Nagaland", "Odisha", "Punjab",
            "Rajasthan", "Sikkim", "Tamil Nadu", "Telangana", "Tripura", "Uttar Pradesh", "Uttarakhand", "West Bengal",
            "Andaman and Nicobar Islands", "Chandigarh", "Dadra and Nagar Haveli and Daman and Diu", "Delhi",
            "Jammu and Kashmir", "Ladakh", "Lakshadweep", "Puducherry");

    private static Map.Entry<String, Place> e(String name, String code, String state, String pin) {
        return Map.entry(name, new Place(name, code, state, pin));
    }

    public static Optional<Place> find(String name) { return Optional.ofNullable(name == null ? null : BY_NAME.get(name)); }

    /** Station code of a terminal ("" if unknown). */
    public static String stationCode(String terminal) { return find(terminal).map(Place::code).orElse(""); }

    /** Terminal whose station code this is, if any (eT-RR from/to codes). */
    public static Optional<String> terminalByCode(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        return RouteCatalog.TERMINALS.stream().filter(t -> code.equalsIgnoreCase(stationCode(t))).findFirst();
    }
}
