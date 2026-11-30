package com.moneytracker.seed;

import com.moneytracker.common.Dates;
import com.moneytracker.dto.AuthDtos.SignupRequest;
import com.moneytracker.entity.BaseEntity;
import com.moneytracker.entity.Category;
import com.moneytracker.entity.ReviewReason;
import com.moneytracker.entity.Transaction;
import com.moneytracker.entity.TxnType;
import com.moneytracker.entity.User;
import com.moneytracker.entity.Wallet;
import com.moneytracker.entity.WalletKind;
import com.moneytracker.repository.CategoryRepository;
import com.moneytracker.repository.TransactionRepository;
import com.moneytracker.repository.UserRepository;
import com.moneytracker.repository.WalletRepository;
import com.moneytracker.service.AuthService;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Fills a demo account with about five months of realistic data so every screen has something to
 * show. Local development only:
 *
 *   ./gradlew seed
 *
 * Signs up the demo user if it doesn't exist yet (which also creates the default wallets and
 * categories), then replaces all of its records. The newest few wait in the review queue
 * (확인할 것) with a mix of reasons. Same generator and seed as the earlier TypeScript script.
 */
@Component
@ConditionalOnProperty(name = "app.seed", havingValue = "true")
public class DemoSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);

    // Test credentials for the local demo account
    static final String DEMO_EMAIL = "demo@example.com";
    static final String DEMO_PASSWORD = "demo-pass-1234";
    static final String DEMO_NAME = "데모";
    // Throwaway account for trying the sign-up form by hand (e.g. from a guest session). Each seed run deletes it.
    static final String SIGNUP_TEST_EMAIL = "signup-test@example.com";
    static final String SIGNUP_TEST_PASSWORD = "signup-pass-1234";
    static final String SIGNUP_TEST_NAME = "테스트";

    private static final int MONTHS = 5;

    private final AuthService auth;
    private final UserRepository users;
    private final WalletRepository wallets;
    private final CategoryRepository categories;
    private final TransactionRepository transactions;
    private final TransactionTemplate tx;
    private final Clock clock;

    public DemoSeeder(
        AuthService auth, UserRepository users, WalletRepository wallets, CategoryRepository categories,
        TransactionRepository transactions, TransactionTemplate tx, Clock clock) {
        this.auth = auth;
        this.users = users;
        this.wallets = wallets;
        this.categories = categories;
        this.transactions = transactions;
        this.tx = tx;
        this.clock = clock;
    }

    // Deterministic randomness (mulberry32) so every seed looks the same
    private int state = 20261113;

    private double rand() {
        state = state + 0x6d2b79f5;
        int t = (state ^ (state >>> 15)) * (1 | state);
        t = (t + ((t ^ (t >>> 7)) * (61 | t))) ^ t;
        return Integer.toUnsignedLong(t ^ (t >>> 14)) / 4294967296.0;
    }

    private boolean chance(double p) {
        return rand() < p;
    }

    private String pick(String... items) {
        return items[(int) Math.floor(rand() * items.length)];
    }

    private long between(long min, long max, long step) {
        return Math.round((min + rand() * (max - min)) / step) * step;
    }

    private long between(long min, long max) {
        return between(min, max, 100);
    }

    @Override
    public void run(ApplicationArguments args) {
        tx.executeWithoutResult(s -> users.findByEmail(SIGNUP_TEST_EMAIL).ifPresent(u -> {
            transactions.deleteAllForUser(u.getId());
            users.delete(u);
        }));
        User demo = users.findByEmail(DEMO_EMAIL).orElse(null);
        if (demo == null) {
            demo = auth.signup(new SignupRequest(DEMO_NAME, DEMO_EMAIL, DEMO_PASSWORD, null), null).user();
            log.info("Created demo user");
        }
        String userId = demo.getId();
        int count = tx.execute(s -> seed(userId));
        log.info("Seeded {} transactions for the demo account", count);
    }

    private int seed(String userId) {
        Map<WalletKind, Wallet> walletByKind = new HashMap<>();
        for (Wallet w : wallets.findByUserIdOrderBySortOrderAscCreatedAtAsc(userId)) walletByKind.putIfAbsent(w.getKind(), w);
        Map<String, String> categoryByName = categories.findByUserIdOrderBySortOrderAscCreatedAtAsc(userId).stream()
            .collect(Collectors.toMap(Category::getName, Category::getId, (a, b) -> a));
        Wallet cashWallet = require(walletByKind.get(WalletKind.CASH), "cash");
        Wallet bankWallet = require(walletByKind.get(WalletKind.BANK), "bank");
        Wallet cardWallet = require(walletByKind.get(WalletKind.CARD), "card");
        String cash = cashWallet.getId();
        String bank = bankWallet.getId();
        String card = cardWallet.getId();

        transactions.deleteAllForUser(userId);
        bankWallet.update(bankWallet.getName(), bankWallet.getKind(), 2_400_000, bankWallet.getColor(), false);
        cashWallet.update(cashWallet.getName(), cashWallet.getKind(), 60_000, cashWallet.getColor(), false);
        cardWallet.update(cardWallet.getName(), cardWallet.getKind(), -380_000, cardWallet.getColor(), false);

        record Row(Transaction.Fields fields, String sourceText) {}
        List<Row> rows = new ArrayList<>();
        Map<YearMonth, Long> cardSpendByMonth = new HashMap<>();

        LocalDate today = Dates.today(clock);
        YearMonth firstMonth = YearMonth.from(today).minusMonths(MONTHS - 1);

        class Rows {
            void add(TxnType type, long amount, LocalDate date, String walletId, String toWalletId, String category,
                String memo, List<String> tags) {
                String categoryId = category == null ? null : requireCategory(categoryByName, category);
                rows.add(new Row(new Transaction.Fields(type, amount, date, walletId, toWalletId, categoryId, memo, tags), ""));
            }

            void expenseOnCard(LocalDate date, long amount, String category, String memo, List<String> tags) {
                add(TxnType.EXPENSE, amount, date, card, null, category, memo, tags);
                cardSpendByMonth.merge(YearMonth.from(date), amount, Long::sum);
            }
        }
        Rows r = new Rows();

        for (LocalDate date = firstMonth.atDay(1); !date.isAfter(today); date = date.plusDays(1)) {
            int day = date.getDayOfMonth();
            YearMonth month = YearMonth.from(date);
            boolean weekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;

            // Monthly fixed items
            if (day == 25) r.add(TxnType.INCOME, 3_200_000, date, bank, null, "급여", "월급", List.of());
            if (day == 1) r.add(TxnType.EXPENSE, 550_000, date, bank, null, "주거·통신", "월세", List.of());
            if (day == 3) r.add(TxnType.EXPENSE, between(60_000, 90_000, 10), date, bank, null, "주거·통신", "관리비", List.of());
            if (day == 5) r.expenseOnCard(date, 65_000, "주거·통신", "휴대폰 요금", List.of());
            if (day == 10) r.expenseOnCard(date, 17_000, "구독", "넷플릭스", List.of());
            if (day == 17) r.expenseOnCard(date, 14_900, "구독", "유튜브 프리미엄", List.of());
            if (day == 20) r.add(TxnType.TRANSFER, 100_000, date, bank, cash, null, "ATM 출금", List.of());
            if (day == month.lengthOfMonth()) {
                r.add(TxnType.INCOME, between(1_000, 4_000, 10), date, bank, null, "금융수입", "예금 이자", List.of());
            }
            // Card bill: pay last month's card spending on the 14th
            if (day == 14) {
                long bill = cardSpendByMonth.getOrDefault(month.minusMonths(1), 380_000L);
                r.add(TxnType.TRANSFER, bill, date, bank, card, null, "카드값", List.of());
            }

            // Everyday spending
            if (!weekend && chance(0.75)) {
                r.expenseOnCard(date, between(4_000, 6_500), "카페·간식", pick("스벅 라떼", "메가커피 아아", "컴포즈 라떼", "빽다방 아아"), List.of());
            }
            if (!weekend) {
                long amount = between(8_000, 13_000, 500);
                String memo = pick("점심 김밥", "점심 국밥", "점심 돈까스", "점심 샐러드", "점심 제육");
                r.expenseOnCard(date, amount, "식비", memo, chance(0.2) ? List.of("회사") : List.of());
                r.expenseOnCard(date, 2_900, "교통", "지하철", List.of());
            }
            if (chance(weekend ? 0.45 : 0.18)) {
                r.expenseOnCard(date, between(18_000, 34_000, 500), "배달", pick("배민 치킨", "배민 피자", "쿠팡이츠 마라탕", "요기요 떡볶이"), List.of());
            }
            if (weekend && chance(0.5)) {
                r.expenseOnCard(date, between(35_000, 95_000, 1_000), "생활", pick("이마트 장보기", "홈플러스", "코스트코"), List.of());
            }
            if (weekend && chance(0.35)) {
                r.expenseOnCard(date, between(25_000, 70_000, 1_000), "식비", pick("저녁 외식", "브런치", "고기"), List.of("데이트"));
            }
            if (chance(0.06)) r.expenseOnCard(date, between(19_000, 89_000, 1_000), "쇼핑", pick("쿠팡 생필품", "무신사 티셔츠", "올리브영"), List.of());
            if (chance(0.04)) r.expenseOnCard(date, between(12_000, 30_000, 1_000), "문화·여가", pick("CGV 영화", "책", "전시"), List.of());
            if (chance(0.03)) r.expenseOnCard(date, between(5_000, 25_000, 500), "건강", pick("약국", "병원"), List.of());
            if (chance(0.12)) {
                long amount = between(1_500, 8_000);
                r.add(TxnType.EXPENSE, amount, date, cash, null, "생활", pick("편의점", "GS25 음료", "CU 간식"), List.of());
            }
            if (chance(0.015)) r.add(TxnType.INCOME, between(200_000, 600_000, 10_000), date, bank, null, "부수입", "외주 작업", List.of());
            if (chance(0.01)) r.add(TxnType.INCOME, between(10_000, 60_000, 1_000), date, bank, null, "기타 수입", "당근 판매", List.of());
        }
        r.add(TxnType.EXPENSE, 100_000, today.minusDays(40), bank, null, "경조사·선물", "친구 결혼식 축의금", List.of());

        // Nothing below calls rand(), so the generated records above stay identical on every run.

        // The last week's everyday spending came from the quick entry box: keep each line as typed.
        LocalDate typedSince = today.minusDays(6);
        Set<String> typedCategories = Set.of("식비", "카페·간식", "배달", "교통").stream()
            .map(name -> requireCategory(categoryByName, name)).collect(Collectors.toSet());
        int typed = 0;
        for (int i = 0; i < rows.size(); i++) {
            Transaction.Fields f = rows.get(i).fields();
            if (f.type() != TxnType.EXPENSE || f.date().isBefore(typedSince) || f.categoryId() == null
                || !typedCategories.contains(f.categoryId())) continue;
            String tags = f.tags().stream().map(tag -> " #" + tag).collect(Collectors.joining());
            rows.set(i, new Row(f, f.memo() + " " + f.amount() + (typed % 3 == 0 ? " 카드" : "") + tags));
            typed += 1;
        }

        // Generated records share one creation time, like a single insert; the pending ones come after.
        Instant seededAt = BaseEntity.now();
        List<Transaction> entities = new ArrayList<>();
        for (Row row : rows) entities.add(Transaction.createAt(userId, row.fields(), null, row.sourceText(), seededAt));

        // The newest records still wait in 확인할 것, one or more for each reason.
        String aiLine = "점심 마라탕 11000 공차 버블티 4800 카드";
        List<Object[]> pending = List.of(
            new Object[] {17_500L, today.minusDays(2), null, "정형외과 진료", ReviewReason.UNCATEGORIZED, "정형외과 진료 17500 카드"},
            new Object[] {12_000L, today.minusDays(1), "생활", "다이소 수납함", ReviewReason.NEW_PLACE, "다이소 수납함 12000"},
            new Object[] {11_000L, today, "식비", "점심 마라탕", ReviewReason.AI, aiLine},
            new Object[] {4_800L, today, "카페·간식", "공차 버블티", ReviewReason.AI, aiLine});
        for (int i = 0; i < pending.size(); i++) {
            Object[] p = pending.get(i);
            String categoryId = p[2] == null ? null : requireCategory(categoryByName, (String) p[2]);
            Transaction.Fields fields = new Transaction.Fields(
                TxnType.EXPENSE, (Long) p[0], (LocalDate) p[1], card, null, categoryId, (String) p[3], List.of());
            // A second apart, so they top their days in a fixed order.
            entities.add(Transaction.createAt(userId, fields, (ReviewReason) p[4], (String) p[5], seededAt.plusSeconds(i + 1)));
        }
        transactions.saveAll(entities);
        log.info("Waiting for review: {}", pending.stream().map(p -> p[1] + " " + p[3] + " (" + p[4] + ")").toList());
        return entities.size();
    }

    private static Wallet require(Wallet wallet, String kind) {
        if (wallet == null) throw new IllegalStateException("Demo user has no " + kind + " wallet");
        return wallet;
    }

    private static String requireCategory(Map<String, String> byName, String name) {
        String id = byName.get(name);
        if (id == null) throw new IllegalStateException("Demo user has no category " + name);
        return id;
    }
}
