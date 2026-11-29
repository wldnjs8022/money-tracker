package com.moneytracker.controller;

import com.moneytracker.common.Dates;
import com.moneytracker.dto.AiDtos.AiParseRequest;
import com.moneytracker.dto.AiDtos.AiParseResult;
import com.moneytracker.dto.OverviewDtos.CountResponse;
import com.moneytracker.dto.OverviewDtos.Dashboard;
import com.moneytracker.dto.OverviewDtos.EntryContext;
import com.moneytracker.dto.OverviewDtos.InboxData;
import com.moneytracker.dto.OverviewDtos.Stats;
import com.moneytracker.security.AuthUser;
import com.moneytracker.service.AiEntryService;
import com.moneytracker.service.DashboardService;
import com.moneytracker.service.LedgerQueryService;
import com.moneytracker.service.StatsService;
import java.time.Clock;
import java.time.YearMonth;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Page-level reads (홈, 기록, 통계), the review badge, the pickers' context and AI quick entry. */
@RestController
@RequestMapping("/api")
public class OverviewController {

    private final LedgerQueryService queries;
    private final DashboardService dashboard;
    private final StatsService stats;
    private final AiEntryService ai;
    private final Clock clock;

    public OverviewController(
        LedgerQueryService queries, DashboardService dashboard, StatsService stats, AiEntryService ai, Clock clock) {
        this.queries = queries;
        this.dashboard = dashboard;
        this.stats = stats;
        this.ai = ai;
        this.clock = clock;
    }

    @GetMapping("/entry-context")
    public EntryContext entryContext(@AuthenticationPrincipal AuthUser user) {
        return queries.entryContext(user);
    }

    @GetMapping("/review-count")
    public CountResponse reviewCount(@AuthenticationPrincipal AuthUser user) {
        return new CountResponse(queries.reviewCount(user));
    }

    @GetMapping("/inbox")
    public InboxData inbox(
        @AuthenticationPrincipal AuthUser user,
        @RequestParam(required = false) String view,
        @RequestParam(required = false) String month,
        @RequestParam(required = false) String type,
        @RequestParam(required = false) String wallet,
        @RequestParam(required = false) String category,
        @RequestParam(required = false) String q) {
        return queries.inbox(user, queries.filters(view, month, null, null, type, wallet, category, q));
    }

    /** A hand-typed future month falls back to this one, as the page's month navigation never goes past it. */
    @GetMapping("/dashboard")
    public Dashboard dashboard(@AuthenticationPrincipal AuthUser user, @RequestParam(required = false) String month) {
        YearMonth current = YearMonth.from(Dates.today(clock));
        YearMonth m = Dates.parseMonth(month);
        return dashboard.dashboard(user, m != null && !m.isAfter(current) ? m : current);
    }

    @GetMapping("/stats")
    public Stats stats(
        @AuthenticationPrincipal AuthUser user,
        @RequestParam String from,
        @RequestParam String to,
        @RequestParam(required = false) String unit) {
        return stats.stats(user, from, to, unit);
    }

    @PostMapping("/ai/parse")
    public AiParseResult aiParse(@AuthenticationPrincipal AuthUser user, @RequestBody AiParseRequest body) {
        return ai.parse(user, body.text());
    }
}
