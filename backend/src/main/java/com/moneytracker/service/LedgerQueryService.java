package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.common.Dates;
import com.moneytracker.common.Ids;
import com.moneytracker.common.Texts;
import com.moneytracker.config.AppProperties;
import com.moneytracker.dto.CategoryDtos.CategoryView;
import com.moneytracker.dto.OverviewDtos.EntryCategory;
import com.moneytracker.dto.OverviewDtos.EntryContext;
import com.moneytracker.dto.OverviewDtos.EntryWallet;
import com.moneytracker.dto.OverviewDtos.InboxData;
import com.moneytracker.dto.OverviewDtos.MonthStats;
import com.moneytracker.dto.OverviewDtos.StatRow;
import com.moneytracker.dto.TransactionDtos.TransactionRow;
import com.moneytracker.dto.WalletDtos.WalletView;
import com.moneytracker.entity.TxnType;
import com.moneytracker.repository.LedgerQueryRepository;
import com.moneytracker.repository.LedgerQueryRepository.RowQuery;
import com.moneytracker.security.AuthUser;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads for the pickers and lists. Every method resolves data for the signed-in user only. */
@Service
@Transactional(readOnly = true)
public class LedgerQueryService {

    private final LedgerQueryRepository ledger;
    private final AppProperties props;
    private final Clock clock;

    public LedgerQueryService(LedgerQueryRepository ledger, AppProperties props, Clock clock) {
        this.ledger = ledger;
        this.props = props;
        this.clock = clock;
    }

    public List<WalletView> wallets(AuthUser user, boolean includeArchived) {
        return ledger.wallets(user.id(), includeArchived);
    }

    public List<CategoryView> categories(AuthUser user) {
        return ledger.categories(user.id());
    }

    /**
     * Data the quick-entry box, transaction form and inbox pickers need. The default wallet is the
     * one spent from most in the last 60 days, else the first card, else the first wallet.
     */
    public EntryContext entryContext(AuthUser user) {
        List<WalletView> active = ledger.wallets(user.id(), false);
        List<CategoryView> categories = ledger.categories(user.id());
        LocalDate today = Dates.today(clock);
        String mostUsed = ledger.mostUsedExpenseWallet(user.id(), today.minusDays(60), today);
        Set<String> activeIds = new LinkedHashSet<>(active.stream().map(WalletView::id).toList());
        String defaultWalletId = mostUsed != null && activeIds.contains(mostUsed)
            ? mostUsed
            : active.stream().filter(w -> w.kind().equals("card")).map(WalletView::id).findFirst()
                .orElse(active.isEmpty() ? null : active.getFirst().id());
        return new EntryContext(
            props.ai().configured(),
            active.stream().map(w -> new EntryWallet(w.id(), w.name(), w.kind(), w.color())).toList(),
            categories.stream()
                .map(c -> new EntryCategory(c.id(), c.name(), c.kind(), c.icon(), c.color(), c.keywords()))
                .toList(),
            defaultWalletId);
    }

    public long reviewCount(AuthUser user) {
        return ledger.countPending(user.id());
    }

    /**
     * What each category usually comes to in a month: the average over the 3 full months before
     * `month`, counting only months that have any records (a new user isn't averaged against empty
     * months). Rounded to the won.
     */
    public Map<String, Long> categoryUsual(AuthUser user, YearMonth month) {
        LocalDate from = month.minusMonths(3).atDay(1);
        LocalDate to = month.atDay(1);
        int months = ledger.monthsWithRecords(user.id(), from, to);
        Map<String, Long> usual = new LinkedHashMap<>();
        if (months == 0) return usual;
        ledger.totalsPerCategory(user.id(), from, to)
            .forEach((categoryId, total) -> usual.put(categoryId, Math.round((double) total / months)));
        return usual;
    }

    /** The filters a record list takes, already checked. */
    public record ListFilters(
        String view, YearMonth month, LocalDate from, LocalDate to, TxnType type, String walletId, String categoryId,
        String q) {}

    /**
     * Parses list parameters the way the 기록 page reads its URL: unknown values fall back to the
     * defaults instead of failing. `from`/`to` (inclusive) replace the month; when either is given,
     * both must form a valid range, checked like /api/stats (400 otherwise).
     */
    public ListFilters filters(
        String view, String month, String from, String to, String type, String wallet, String category, String q) {
        String v = "review".equals(view) || "transfer".equals(view) ? view : "all";
        YearMonth m = Dates.parseMonth(month);
        if (m == null) m = YearMonth.from(Dates.today(clock));
        LocalDate f = null;
        LocalDate t = null;
        if (!Texts.trim(from).isEmpty() || !Texts.trim(to).isEmpty()) {
            StatsService.DayRange range = StatsService.range(from, to);
            f = range.from();
            t = range.to();
        }
        // 지출/수입 and the category don't apply to transfers, so the transfer view ignores them.
        TxnType tt = !v.equals("transfer") && ("income".equals(type) || "expense".equals(type)) ? TxnType.parse(type) : null;
        String w = Ids.normalize(wallet);
        String c = v.equals("transfer") ? null : "none".equals(category) ? "none" : Ids.normalize(category);
        String query = q == null ? null : Texts.cut(Texts.trim(q), 100);
        if (query != null && query.isEmpty()) query = null;
        return new ListFilters(v, m, f, t, tt, w, c, query);
    }

    private RowQuery rowQuery(ListFilters f) {
        boolean review = f.view().equals("review");
        LocalDate from = review ? null : f.from() != null ? f.from() : f.month().atDay(1);
        LocalDate to = review ? null : f.to() != null ? f.to().plusDays(1) : f.month().plusMonths(1).atDay(1);
        TxnType type = f.view().equals("transfer") ? TxnType.TRANSFER : f.type();
        return new RowQuery(from, to, review, type, f.walletId(), f.categoryId(), f.q(), false, null);
    }

    public List<TransactionRow> list(AuthUser user, ListFilters f) {
        return ledger.rows(user.id(), rowQuery(f));
    }

    /**
     * Everything the 기록 page needs for one URL state. The side insights (같은 메모, the category card)
     * need each relevant month unfiltered: the plain 전체 view already is that list; the review view
     * needs every month its pending records fall in (pending lists are short, so load them all).
     */
    public InboxData inbox(AuthUser user, ListFilters f) {
        List<TransactionRow> rows = list(user, f);
        boolean unfiltered = f.type() == null && f.walletId() == null && f.categoryId() == null && f.q() == null;
        Set<YearMonth> months = new LinkedHashSet<>();
        if (f.view().equals("review")) {
            rows.forEach(r -> months.add(YearMonth.parse(r.date().substring(0, 7))));
        } else {
            months.add(f.month());
        }
        Map<String, MonthStats> stats = new LinkedHashMap<>();
        for (YearMonth m : months) {
            List<TransactionRow> monthRows = f.view().equals("all") && unfiltered && f.from() == null && m.equals(f.month())
                ? rows
                : ledger.rows(user.id(), RowQuery.between(m.atDay(1), m.plusMonths(1).atDay(1)));
            List<StatRow> statRows = monthRows.stream()
                .map(r -> new StatRow(r.id(), r.type(), r.amount(), r.date(), r.memo(), r.categoryId()))
                .toList();
            stats.put(m.toString(), new MonthStats(statRows, categoryUsual(user, m)));
        }
        return new InboxData(rows, stats, ledger.countPending(user.id()));
    }

    /** The month parameter of an endpoint that needs one (400 when it isn't YYYY-MM). */
    public static YearMonth requireMonth(String month) {
        YearMonth m = Dates.parseMonth(month);
        if (m == null) throw ApiException.badRequest("월이 올바르지 않아요.");
        return m;
    }
}
