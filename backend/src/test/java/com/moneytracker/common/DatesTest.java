package com.moneytracker.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

class DatesTest {

    @Test
    void takesRealDaysInTheAppsYears() {
        assertThat(Dates.parseDate("2026-11-22")).isEqualTo(LocalDate.of(2026, 11, 22));
        assertThat(Dates.parseDate("1900-01-01")).isNotNull();
        assertThat(Dates.parseDate("2999-12-31")).isNotNull();
        assertThat(Dates.parseDate("1899-12-31")).isNull();
        assertThat(Dates.parseDate("3000-01-01")).isNull();
        assertThat(Dates.parseDate("9999-12-31")).isNull();
        assertThat(Dates.parseDate("2026-02-30")).isNull();
        assertThat(Dates.parseDate("2026-1-5")).isNull();
    }

    @Test
    void takesMonthsInTheAppsYears() {
        assertThat(Dates.parseMonth("2026-11")).isEqualTo(YearMonth.of(2026, 11));
        assertThat(Dates.parseMonth("2999-12")).isNotNull();
        assertThat(Dates.parseMonth("9999-12")).isNull();
        assertThat(Dates.parseMonth("0000-01")).isNull();
        assertThat(Dates.parseMonth("2026-13")).isNull();
    }
}
