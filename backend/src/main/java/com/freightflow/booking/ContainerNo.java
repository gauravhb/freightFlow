package com.freightflow.booking;

/** ISO 6346 container number check (BKG-004): 4 letters + 6 digits + check digit. */
public final class ContainerNo {
    private ContainerNo() {}

    public static boolean valid(String no) {
        if (no == null || !no.matches("[A-Z]{3}[UJZ][0-9]{7}")) return false;
        return checkDigit(no.substring(0, 10)) == no.charAt(10) - '0';
    }

    public static int checkDigit(String first10) {
        int sum = 0;
        for (int i = 0; i < 10; i++) {
            char ch = first10.charAt(i);
            int v = Character.isDigit(ch) ? ch - '0' : letterValue(ch);
            sum += v << i;
        }
        return sum % 11 % 10;
    }

    /** A=10, skipping multiples of 11 (11, 22, 33). */
    static int letterValue(char c) {
        int v = 10;
        for (char x = 'A'; x < c; x++) {
            v++;
            if (v % 11 == 0) v++;
        }
        return v;
    }

    /** Helper for seeds and tests: append the correct check digit. */
    public static String withCheckDigit(String first10) { return first10 + checkDigit(first10); }
}
