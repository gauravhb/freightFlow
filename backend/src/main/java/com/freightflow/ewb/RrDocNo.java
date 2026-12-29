package com.freightflow.ewb;

/**
 * EWB-011: the rail Part B transport document number, built from the RR as printed. The only place that knows the
 * format. To verify in the GSP sandbox (portal errors 394, 385, 823, 382, 821, 645).
 */
public final class RrDocNo {
    private RrDocNo() {}

    public enum Kind { FOIS, LEASED, PARCEL }

    /**
     * FOIS = "F" + from-station code + RR (e.g. FDLIB282000012); leased wagon = "L" + RR;
     * railway parcel = "P" + station code + parcel way bill number.
     */
    public static String build(Kind kind, String stationCode, String rrOrPwb) {
        String code = stationCode == null ? "" : stationCode.trim().toUpperCase();
        String no = rrOrPwb == null ? "" : rrOrPwb.replaceAll("\\s", "");
        return switch (kind) {
            case FOIS -> "F" + code + no;
            case LEASED -> "L" + no;
            case PARCEL -> "P" + code + no;
        };
    }

    /** Shape the portal accepts for a FOIS RR (used by the mock to raise an RR alert). */
    public static boolean looksValidFois(String docNo) {
        return docNo != null && docNo.matches("F[A-Z]{2,5}\\d{9}");
    }
}
