package com.moneytracker.common;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.regex.Pattern;

/**
 * All calendar dates in the app are Korea-time days ("YYYY-MM-DD"). Timestamps stay UTC.
 * Never derive "today" from UTC: before 9am KST it is still yesterday there.
 */
public final class Dates {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    /**
     * Years the app takes. Wide enough for any ledger, and every date the queries derive from one
     * (the day after, the same span before) stays inside MySQL's DATE range: 9999-12-31 used to
     * end in a 500.
     */
    public static final int MIN_YEAR = 1900;
    public static final int MAX_YEAR = 2999;

    private Dates() {}

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(KST));
    }

    /** A strict YYYY-MM-DD that is a real day between MIN_YEAR and MAX_YEAR, or null. */
    public static LocalDate parseDate(String value) {
        if (value == null || !DATE.matcher(value).matches()) return null;
        try {
            LocalDate date = LocalDate.parse(value);
            return inRange(date.getYear()) ? date : null;
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** A strict YYYY-MM between MIN_YEAR and MAX_YEAR, or null. */
    public static YearMonth parseMonth(String value) {
        if (value == null || !MONTH.matcher(value).matches()) return null;
        YearMonth month = YearMonth.parse(value);
        return inRange(month.getYear()) ? month : null;
    }

    private static boolean inRange(int year) {
        return year >= MIN_YEAR && year <= MAX_YEAR;
    }
}
