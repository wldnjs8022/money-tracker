package com.moneytracker.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.moneytracker.dto.TransactionDtos.TransactionRow;
import com.moneytracker.dto.WalletDtos.WalletView;
import java.util.List;
import java.util.Map;

/** Read models for the pickers, the 기록 page, 홈 and 통계. */
public final class OverviewDtos {

    private OverviewDtos() {}

    public record EntryWallet(String id, String name, String kind, String color) {}

    public record EntryCategory(String id, String name, String kind, String icon, String color, List<String> keywords) {}

    public record EntryContext(
        boolean aiEnabled, List<EntryWallet> wallets, List<EntryCategory> categories, String defaultWalletId) {}

    public record StatRow(String id, String type, long amount, String date, String memo, String categoryId) {}

    public record MonthStats(List<StatRow> rows, Map<String, Long> usual) {}

    public record InboxData(List<TransactionRow> rows, Map<String, MonthStats> stats, long reviewCount) {}

    public record CountResponse(long count) {}

    public record Totals(long income, long expense) {}

    public record CategoryTotal(String categoryId, String name, String icon, String color, long total, long count) {}

    public record MonthTotals(String month, long income, long expense) {}

    public record CumulativePoint(int day, Long current, Long previous) {}

    public record CalendarDay(String date, long expense, boolean future) {}

    public record NetWorthPoint(String month, long netWorth) {}

    public record Dashboard(
        String month,
        // Named explicitly: a boolean "is" accessor could otherwise be read as "currentMonth".
        @JsonProperty("isCurrentMonth") boolean isCurrentMonth,
        int dayOfMonth,
        Totals summary,
        long prevExpense,
        List<CategoryTotal> byCategory,
        List<MonthTotals> trend,
        List<CumulativePoint> cumulative,
        List<CalendarDay> days,
        List<NetWorthPoint> netTrend,
        List<TransactionRow> topExpenses,
        List<WalletView> wallets,
        long activeNetWorth,
        long activeAssets,
        long activeDebts,
        List<TransactionRow> recent,
        long reviewCount) {}

    public record PreviousTotals(String from, String to, long income, long expense) {}

    public record Bucket(String start, String end, long income, long expense, long netWorth) {}

    public record Stats(
        String from,
        String to,
        String unit,
        long days,
        Totals summary,
        PreviousTotals previous,
        List<Bucket> buckets,
        long openingNetWorth,
        List<CategoryTotal> expenseCategories,
        List<CategoryTotal> incomeCategories) {}
}
