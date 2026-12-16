package com.freightflow.common;

/** Money is stored as integer paise. */
public final class Money {
    private Money() {}

    public static long rupeesToPaise(long rupees) { return rupees * 100; }

    /** "₹1,23,456" (Indian grouping, no decimals). */
    public static String inr(long paise) {
        long rupees = Math.round(paise / 100.0);
        String sign = rupees < 0 ? "-" : "";
        String d = Long.toString(Math.abs(rupees));
        if (d.length() <= 3) return sign + "₹" + d;
        String last3 = d.substring(d.length() - 3);
        StringBuilder head = new StringBuilder(d.substring(0, d.length() - 3));
        for (int i = head.length() - 2; i > 0; i -= 2) head.insert(i, ',');
        return sign + "₹" + head + "," + last3;
    }
}
