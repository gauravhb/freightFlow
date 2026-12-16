package com.freightflow.common;

import java.text.NumberFormat;
import java.util.Locale;

/** Money is stored as integer paise. */
public final class Money {
    private Money() {}

    public static long rupeesToPaise(long rupees) { return rupees * 100; }

    /** "₹1,23,456" (Indian grouping, no decimals). */
    public static String inr(long paise) {
        NumberFormat f = NumberFormat.getIntegerInstance(Locale.forLanguageTag("en-IN"));
        return "₹" + f.format(Math.round(paise / 100.0));
    }
}
