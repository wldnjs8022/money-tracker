package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.common.Dates;
import com.moneytracker.dto.OverviewDtos.Bucket;
import com.moneytracker.dto.OverviewDtos.PreviousTotals;
import com.moneytracker.dto.OverviewDtos.Stats;
import com.moneytracker.dto.OverviewDtos.Totals;
import com.moneytracker.entity.TxnType;
import com.moneytracker.repository.LedgerQueryRepository;
import com.moneytracker.security.AuthUser;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 통계: income, expense and net worth for any range of days, bucketed by day, week (Monday to
 * Sunday) or month. Net worth is every wallet's opening balance plus income − expense up to a day;
 * transfers stay inside the user's own wallets, so they never move it.
 */
@Service
@Transactional(readOnly = true)
public class StatsService {

    /** About ten years. */
    static final long MAX_DAYS = 3_700;

    public enum Unit {
        DAY("day"), WEEK("week"), MONTH("month");

        final String value;

        Unit(String value) {
            this.value = value;
        }

        static Unit parse(String value) {
            for (Unit u : values()) if (u.value.equals(value)) return u;
            return null;
        }

        /** The unit 기간 uses when none is given: days up to a month, weeks up to half a year. */
        static Unit auto(long days) {
            return days <= 31 ? DAY : days <= 185 ? WEEK : MONTH;
        }
    }

    private final LedgerQueryRepository ledger;

    public StatsService(LedgerQueryRepository ledger) {
        this.ledger = ledger;
    }

    /** An inclusive day range the API was asked for. */
    record DayRange(LocalDate from, LocalDate to) {
        long days() {
            return ChronoUnit.DAYS.between(from, to) + 1;
        }
    }

    /** Checks an inclusive `from`/`to` pair: two valid dates, in order, at most MAX_DAYS long. */
    static DayRange range(String fromText, String toText) {
        LocalDate from = Dates.parseDate(fromText);
        LocalDate to = Dates.parseDate(toText);
        if (from == null || to == null) throw ApiException.badRequest("기간이 올바르지 않아요.");
        if (to.isBefore(from)) throw ApiException.badRequest("끝나는 날이 시작하는 날보다 빨라요.");
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw ApiException.badRequest("기간은 10년까지 볼 수 있어요.");
        return new DayRange(from, to);
    }

    public Stats stats(AuthUser user, String fromText, String toText, String unitText) {
        DayRange asked = range(fromText, toText);
        LocalDate from = asked.from();
        LocalDate to = asked.to();
        long days = asked.days();
        Unit unit = unitText == null || unitText.isBlank() ? Unit.auto(days) : Unit.parse(unitText);
        if (unit == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);

        String userId = user.id();
        LocalDate end = to.plusDays(1);
        Map<LocalDate, Totals> daily = ledger.totalsByDay(userId, from, end);
        long openingNetWorth = ledger.openingTotal(userId) + ledger.netFlowBefore(userId, from);

        long income = 0;
        long expense = 0;
        long netWorth = openingNetWorth;
        List<Bucket> buckets = new ArrayList<>();
        for (LocalDate[] range : buckets(from, to, unit)) {
            long bucketIncome = 0;
            long bucketExpense = 0;
            for (LocalDate d = range[0]; !d.isAfter(range[1]); d = d.plusDays(1)) {
                Totals t = daily.get(d);
                if (t == null) continue;
                bucketIncome += t.income();
                bucketExpense += t.expense();
            }
            income += bucketIncome;
            expense += bucketExpense;
            netWorth += bucketIncome - bucketExpense;
            buckets.add(new Bucket(range[0].toString(), range[1].toString(), bucketIncome, bucketExpense, netWorth));
        }

        LocalDate prevTo = from.minusDays(1);
        LocalDate prevFrom = from.minusDays(days);
        Totals previous = ledger.totals(userId, prevFrom, from);

        return new Stats(
            from.toString(),
            to.toString(),
            unit.value,
            days,
            new Totals(income, expense),
            new PreviousTotals(prevFrom.toString(), prevTo.toString(), previous.income(), previous.expense()),
            buckets,
            openingNetWorth,
            ledger.totalsByCategory(userId, TxnType.EXPENSE, from, end),
            ledger.totalsByCategory(userId, TxnType.INCOME, from, end));
    }

    /** [start, end] pairs (inclusive) covering from..to, cut at unit boundaries and clipped to the range. */
    static List<LocalDate[]> buckets(LocalDate from, LocalDate to, Unit unit) {
        List<LocalDate[]> out = new ArrayList<>();
        LocalDate start = from;
        while (!start.isAfter(to)) {
            LocalDate end = switch (unit) {
                case DAY -> start;
                case WEEK -> start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
                case MONTH -> start.with(TemporalAdjusters.lastDayOfMonth());
            };
            if (end.isAfter(to)) end = to;
            out.add(new LocalDate[] {start, end});
            start = end.plusDays(1);
        }
        return out;
    }
}
