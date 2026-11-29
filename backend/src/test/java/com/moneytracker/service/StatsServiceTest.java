package com.moneytracker.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.moneytracker.service.StatsService.Unit;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatsServiceTest {

    private static List<String> ranges(String from, String to, Unit unit) {
        return StatsService.buckets(LocalDate.parse(from), LocalDate.parse(to), unit).stream()
            .map(r -> r[0] + "~" + r[1]).toList();
    }

    @Test
    void weeksRunMondayToSundayAndAreClippedToTheRange() {
        assertThat(ranges("2026-11-01", "2026-11-30", Unit.WEEK)).containsExactly(
            "2026-11-01~2026-11-01", // a Sunday
            "2026-11-02~2026-11-08",
            "2026-11-09~2026-11-15",
            "2026-11-16~2026-11-22",
            "2026-11-23~2026-11-29",
            "2026-11-30~2026-11-30");
    }

    @Test
    void monthsFollowTheCalendar() {
        assertThat(ranges("2026-01-15", "2026-03-10", Unit.MONTH))
            .containsExactly("2026-01-15~2026-01-31", "2026-02-01~2026-02-28", "2026-03-01~2026-03-10");
    }

    @Test
    void daysAreOneBucketEach() {
        assertThat(ranges("2026-11-21", "2026-11-23", Unit.DAY))
            .containsExactly("2026-11-21~2026-11-21", "2026-11-22~2026-11-22", "2026-11-23~2026-11-23");
    }

    @Test
    void rangePicksItsOwnUnit() {
        assertThat(Unit.auto(31)).isEqualTo(Unit.DAY);
        assertThat(Unit.auto(32)).isEqualTo(Unit.WEEK);
        assertThat(Unit.auto(185)).isEqualTo(Unit.WEEK);
        assertThat(Unit.auto(186)).isEqualTo(Unit.MONTH);
    }
}
