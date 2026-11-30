package com.moneytracker.service;

import com.moneytracker.common.Dates;
import com.moneytracker.dto.OverviewDtos.CalendarDay;
import com.moneytracker.dto.OverviewDtos.CumulativePoint;
import com.moneytracker.dto.OverviewDtos.Dashboard;
import com.moneytracker.dto.OverviewDtos.MonthTotals;
import com.moneytracker.dto.OverviewDtos.NetWorthPoint;
import com.moneytracker.dto.OverviewDtos.Totals;
import com.moneytracker.dto.TransactionDtos.TransactionRow;
import com.moneytracker.dto.WalletDtos.WalletView;
import com.moneytracker.entity.TxnType;
import com.moneytracker.repository.LedgerQueryRepository;
import com.moneytracker.repository.LedgerQueryRepository.RowQuery;
import com.moneytracker.security.AuthUser;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 홈: a calm overview of one month. */
@Service
@Transactional(readOnly = true)
public class DashboardService {

    private final LedgerQueryRepository ledger;
    private final Clock clock;

    public DashboardService(LedgerQueryRepository ledger, Clock clock) {
        this.ledger = ledger;
        this.clock = clock;
    }

    public Dashboard dashboard(AuthUser user, YearMonth month) {
        String userId = user.id();
        LocalDate today = Dates.today(clock);
        LocalDate from = month.atDay(1);
        LocalDate to = month.plusMonths(1).atDay(1);
        YearMonth prevMonth = month.minusMonths(1);
        boolean isCurrentMonth = !today.isBefore(from) && today.isBefore(to);

        // Compare like with like: on Nov 13, compare against Oct 1–13, not all of October.
        int dayOfMonth = isCurrentMonth ? today.getDayOfMonth() : month.lengthOfMonth();
        int prevCutoffDay = Math.min(dayOfMonth, prevMonth.lengthOfMonth());
        LocalDate prevTo = prevMonth.atDay(prevCutoffDay).plusDays(1);

        Totals summary = ledger.totals(userId, from, to);
        Totals prevSummary = ledger.totals(userId, prevMonth.atDay(1), prevTo);
        var byCategory = ledger.totalsByCategory(userId, TxnType.EXPENSE, from, to);

        // 6-month trend, oldest first, with empty months filled in
        Map<String, Totals> trendRows = ledger.totalsByMonth(userId, month.minusMonths(5).atDay(1), to);
        List<MonthTotals> trend = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            YearMonth m = month.minusMonths(5 - i);
            Totals t = trendRows.getOrDefault(m.toString(), new Totals(0, 0));
            trend.add(new MonthTotals(m.toString(), t.income(), t.expense()));
        }

        // Cumulative spending by day of month: this month vs last month
        Map<LocalDate, Totals> daily = ledger.totalsByDay(userId, prevMonth.atDay(1), to);
        int maxDays = Math.max(month.lengthOfMonth(), prevMonth.lengthOfMonth());
        long thisRunning = 0;
        long prevRunning = 0;
        List<CumulativePoint> cumulative = new ArrayList<>();
        for (int i = 0; i < maxDays; i++) {
            boolean inThis = i < month.lengthOfMonth()
                && (!isCurrentMonth || !month.atDay(i + 1).isAfter(today));
            boolean inPrev = i < prevMonth.lengthOfMonth();
            if (inThis) thisRunning += expenseOn(daily, month.atDay(i + 1));
            if (inPrev) prevRunning += expenseOn(daily, prevMonth.atDay(i + 1));
            cumulative.add(new CumulativePoint(i + 1, inThis ? thisRunning : null, inPrev ? prevRunning : null));
        }

        // One cell per day of the month for the spending calendar
        List<CalendarDay> days = new ArrayList<>();
        for (int i = 1; i <= month.lengthOfMonth(); i++) {
            LocalDate date = month.atDay(i);
            days.add(new CalendarDay(date.toString(), expenseOn(daily, date), date.isAfter(today)));
        }

        // Active wallets only. Net worth over every wallet, archived included, is netTrend's last point.
        List<WalletView> wallets = ledger.wallets(userId, false);
        long activeNetWorth = wallets.stream().mapToLong(WalletView::balance).sum();
        long activeAssets = wallets.stream().mapToLong(WalletView::balance).filter(b -> b > 0).sum();
        long activeDebts = wallets.stream().mapToLong(WalletView::balance).filter(b -> b < 0).sum();

        List<TransactionRow> recent = ledger.rows(userId, RowQuery.all().limit(6));
        List<TransactionRow> topExpenses = ledger.rows(userId,
            RowQuery.between(from, to).withType(TxnType.EXPENSE).biggestFirst(5));

        return new Dashboard(
            month.toString(),
            isCurrentMonth,
            dayOfMonth,
            summary,
            prevSummary.expense(),
            byCategory,
            trend,
            cumulative,
            days,
            netWorthTrend(userId, today, 6),
            topExpenses,
            wallets,
            activeNetWorth,
            activeAssets,
            activeDebts,
            recent,
            ledger.countPending(userId));
    }

    private static long expenseOn(Map<LocalDate, Totals> daily, LocalDate date) {
        Totals t = daily.get(date);
        return t == null ? 0 : t.expense();
    }

    /**
     * Net worth at the end of each of the last `months` months (the current month is "today").
     * Walks back from today's balances: transfers net to zero, so only income − expense moves it.
     * The last point is the wallet total, matching 계좌, so it includes records entered ahead.
     */
    List<NetWorthPoint> netWorthTrend(String userId, LocalDate today, int months) {
        YearMonth current = YearMonth.from(today);
        long value = ledger.wallets(userId, true).stream().mapToLong(WalletView::balance).sum();
        Map<String, Long> flows = ledger.netFlowByMonth(userId, current.minusMonths(months - 1L).atDay(1));
        // Balances count records dated after this month too. Keep them in the current point (it
        // matches 계좌) and take them out on the first step back, so earlier points are true month-ends.
        long ahead = flows.entrySet().stream()
            .filter(e -> e.getKey().compareTo(current.toString()) > 0)
            .mapToLong(Map.Entry::getValue)
            .sum();
        LinkedList<NetWorthPoint> points = new LinkedList<>();
        for (int i = 0; i < months; i++) {
            YearMonth m = current.minusMonths(i);
            points.addFirst(new NetWorthPoint(m.toString(), value));
            value -= flows.getOrDefault(m.toString(), 0L) + (i == 0 ? ahead : 0);
        }
        return points;
    }
}
