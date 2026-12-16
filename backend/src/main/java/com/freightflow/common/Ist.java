package com.freightflow.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** India Standard Time helpers. Business rules are evaluated in IST; storage is UTC. */
public final class Ist {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DDMMYY = DateTimeFormatter.ofPattern("ddMMyy");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm");

    private Ist() {}

    public static LocalDate date(Instant i) { return i.atZone(ZONE).toLocalDate(); }

    public static ZonedDateTime zoned(Instant i) { return i.atZone(ZONE); }

    /** 23:59 IST on the given date: the moment an EWB validity day ends. */
    public static Instant endOfDay(LocalDate d) { return d.atTime(23, 59).atZone(ZONE).toInstant(); }

    public static Instant at(LocalDate d, int hour, int minute) { return d.atTime(hour, minute).atZone(ZONE).toInstant(); }

    public static String ddmmyy(Instant i) { return DDMMYY.format(i.atZone(ZONE)); }

    /** Indian financial year label, April to March, e.g. "26-27". */
    public static String financialYear(Instant i) {
        LocalDate d = date(i);
        int start = d.getMonthValue() >= 4 ? d.getYear() : d.getYear() - 1;
        return String.format("%02d-%02d", start % 100, (start + 1) % 100);
    }

    public static String formatDate(Instant i) { return i == null ? "" : DATE.format(i.atZone(ZONE)); }

    public static String formatDateTime(Instant i) { return i == null ? "" : DATE_TIME.format(i.atZone(ZONE)); }
}
