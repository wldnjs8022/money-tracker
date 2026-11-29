package com.moneytracker.repository;

import com.moneytracker.common.Texts;
import com.moneytracker.dto.CategoryDtos.CategoryView;
import com.moneytracker.dto.OverviewDtos.CategoryTotal;
import com.moneytracker.dto.OverviewDtos.Totals;
import com.moneytracker.dto.TransactionDtos.TransactionRow;
import com.moneytracker.dto.WalletDtos.WalletView;
import com.moneytracker.entity.TxnType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The read side: lists and sums the screens show, in plain SQL. Writes go through the JPA
 * entities; reads that join, group and sum live here so each one is a single query.
 * Every method is scoped to one user.
 */
@Repository
public class LedgerQueryRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public LedgerQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ───────────────────────── Wallets ─────────────────────────

    /**
     * Balance = opening balance + income − expense − transfers out + transfers in. Split into one
     * subquery per side so each can use its index.
     */
    private static final String WALLETS = """
        SELECT w.id, w.name, w.kind, w.color, w.opening_balance, w.archived, w.sort_order,
               w.opening_balance
                 + COALESCE((SELECT SUM(CASE WHEN t.type = 'income' THEN t.amount ELSE -t.amount END)
                             FROM transactions t WHERE t.wallet_id = w.id), 0)
                 + COALESCE((SELECT SUM(t.amount) FROM transactions t WHERE t.to_wallet_id = w.id), 0) AS balance,
               (SELECT COUNT(*) FROM transactions t WHERE t.wallet_id = w.id)
                 + (SELECT COUNT(*) FROM transactions t WHERE t.to_wallet_id = w.id) AS txn_count
        FROM wallets w
        WHERE w.user_id = :userId %s
        ORDER BY w.archived, w.sort_order, w.created_at, w.id
        """;

    public List<WalletView> wallets(String userId, boolean includeArchived) {
        String sql = WALLETS.formatted(includeArchived ? "" : "AND w.archived = FALSE");
        return jdbc.query(sql, Map.of("userId", userId), (rs, i) -> new WalletView(
            rs.getString("id"),
            rs.getString("name"),
            rs.getString("kind"),
            rs.getString("color"),
            rs.getLong("opening_balance"),
            rs.getBoolean("archived"),
            rs.getInt("sort_order"),
            rs.getLong("balance"),
            rs.getLong("txn_count")));
    }

    /** Sum of every wallet's opening balance, archived included. */
    public long openingTotal(String userId) {
        Long total = jdbc.queryForObject(
            "SELECT COALESCE(SUM(opening_balance), 0) FROM wallets WHERE user_id = :userId",
            Map.of("userId", userId), Long.class);
        return total == null ? 0 : total;
    }

    /**
     * The wallet the user spent from most in the window (active wallets only, so a retired card
     * doesn't hide the runner-up). Ties go to the one used last, then the id, so it is stable.
     */
    public String mostUsedExpenseWallet(String userId, LocalDate since, LocalDate until) {
        List<String> ids = jdbc.queryForList("""
            SELECT t.wallet_id FROM transactions t
            JOIN wallets w ON w.id = t.wallet_id AND w.user_id = :userId AND w.archived = FALSE
            WHERE t.user_id = :userId AND t.type = 'expense' AND t.date BETWEEN :since AND :until
            GROUP BY t.wallet_id
            ORDER BY COUNT(*) DESC, MAX(t.date) DESC, t.wallet_id
            LIMIT 1
            """, new MapSqlParameterSource("userId", userId).addValue("since", since).addValue("until", until),
            String.class);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    // ───────────────────────── Categories ─────────────────────────

    /** Active categories, income before expense (the order the parser and AI refs see them in). */
    public List<CategoryView> categories(String userId) {
        Map<String, List<String>> keywords = keywordsByCategory(userId);
        return jdbc.query("""
            SELECT c.id, c.kind, c.name, c.icon, c.color, c.sort_order,
                   (SELECT COUNT(*) FROM transactions t WHERE t.category_id = c.id) AS txn_count
            FROM categories c
            WHERE c.user_id = :userId AND c.archived = FALSE
            ORDER BY CASE c.kind WHEN 'income' THEN 0 ELSE 1 END, c.sort_order, c.created_at, c.id
            """, Map.of("userId", userId), (rs, i) -> new CategoryView(
            rs.getString("id"),
            rs.getString("kind"),
            rs.getString("name"),
            rs.getString("icon"),
            rs.getString("color"),
            keywords.getOrDefault(rs.getString("id"), List.of()),
            rs.getInt("sort_order"),
            rs.getLong("txn_count")));
    }

    private Map<String, List<String>> keywordsByCategory(String userId) {
        Map<String, List<String>> out = new HashMap<>();
        jdbc.query("""
            SELECT k.category_id, k.keyword FROM category_keywords k
            JOIN categories c ON c.id = k.category_id
            WHERE c.user_id = :userId
            ORDER BY k.category_id, k.position
            """, Map.of("userId", userId), rs -> {
            out.computeIfAbsent(rs.getString("category_id"), k -> new ArrayList<>()).add(rs.getString("keyword"));
        });
        return out;
    }

    // ───────────────────────── Records ─────────────────────────

    /**
     * Which records a list shows. `from`/`toExclusive` bound the date unless null; `pendingOnly`
     * keeps the review queue; `categoryId` "none" means uncategorized (transfers excluded);
     * `q` matches memo, category name or a tag, ignoring case (the column collation is _ci); one that
     * starts with # keeps the records with that tag and not a longer one.
     */
    public record RowQuery(
        LocalDate from,
        LocalDate toExclusive,
        boolean pendingOnly,
        TxnType type,
        String walletId,
        String categoryId,
        String q,
        boolean biggestFirst,
        Integer limit) {

        public static RowQuery between(LocalDate from, LocalDate toExclusive) {
            return new RowQuery(from, toExclusive, false, null, null, null, null, false, null);
        }

        public static RowQuery all() {
            return new RowQuery(null, null, false, null, null, null, null, false, null);
        }

        public RowQuery withType(TxnType type) {
            return new RowQuery(from, toExclusive, pendingOnly, type, walletId, categoryId, q, biggestFirst, limit);
        }

        public RowQuery biggestFirst(int limit) {
            return new RowQuery(from, toExclusive, pendingOnly, type, walletId, categoryId, q, true, limit);
        }

        public RowQuery limit(int limit) {
            return new RowQuery(from, toExclusive, pendingOnly, type, walletId, categoryId, q, biggestFirst, limit);
        }
    }

    private static final String ROW_SELECT = """
        SELECT t.id, t.type, t.amount, t.date, t.memo, t.wallet_id, t.to_wallet_id, t.category_id,
               w.name AS wallet_name, w.color AS wallet_color, tw.name AS to_wallet_name,
               c.name AS category_name, c.icon AS category_icon, c.color AS category_color,
               t.created_at, t.review_reason, t.reviewed_at, t.source_text
        FROM transactions t
        JOIN wallets w ON w.id = t.wallet_id
        LEFT JOIN wallets tw ON tw.id = t.to_wallet_id
        LEFT JOIN categories c ON c.id = t.category_id
        """;

    /**
     * Rows for one list, newest first (or biggest first). Orders end on the id: rows saved together
     * share createdAt, and without it a list could reshuffle after an unrelated edit.
     */
    public List<TransactionRow> rows(String userId, RowQuery query) {
        StringBuilder sql = new StringBuilder(ROW_SELECT).append("WHERE t.user_id = :userId");
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
        if (query.from() != null) {
            sql.append(" AND t.date >= :from");
            params.addValue("from", query.from());
        }
        if (query.toExclusive() != null) {
            sql.append(" AND t.date < :to");
            params.addValue("to", query.toExclusive());
        }
        if (query.pendingOnly()) sql.append(" AND t.review_pending = TRUE");
        if (query.type() != null) {
            sql.append(" AND t.type = :type");
            params.addValue("type", query.type().value());
        }
        if (query.walletId() != null) {
            sql.append(" AND (t.wallet_id = :walletId OR t.to_wallet_id = :walletId)");
            params.addValue("walletId", query.walletId());
        }
        if ("none".equals(query.categoryId())) {
            sql.append(" AND t.category_id IS NULL AND t.type <> 'transfer'");
        } else if (query.categoryId() != null) {
            sql.append(" AND t.category_id = :categoryId");
            params.addValue("categoryId", query.categoryId());
        }
        if (query.q() != null && query.q().startsWith("#")) {
            String tag = Texts.tag(query.q());
            if (!tag.isEmpty()) {
                sql.append(" AND EXISTS (SELECT 1 FROM transaction_tags tt WHERE tt.transaction_id = t.id AND tt.tag = :tag)");
                params.addValue("tag", tag);
            }
        } else if (query.q() != null && !query.q().isBlank()) {
            sql.append(" AND (t.memo LIKE :q OR c.name LIKE :q")
                .append(" OR EXISTS (SELECT 1 FROM transaction_tags tt WHERE tt.transaction_id = t.id AND tt.tag LIKE :q))");
            params.addValue("q", "%" + escapeLike(query.q()) + "%");
        }
        sql.append(query.biggestFirst()
            ? " ORDER BY t.amount DESC, t.date DESC, t.id DESC"
            : " ORDER BY t.date DESC, t.created_at DESC, t.id DESC");
        if (query.limit() != null) {
            sql.append(" LIMIT :limit");
            params.addValue("limit", query.limit());
        }
        List<TransactionRow> rows = jdbc.query(sql.toString(), params, (rs, i) -> toRow(rs));
        return withTags(rows);
    }

    private static String escapeLike(String q) {
        return q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static TransactionRow toRow(ResultSet rs) throws SQLException {
        Instant reviewedAt = instant(rs, "reviewed_at");
        String reason = rs.getString("review_reason");
        return new TransactionRow(
            rs.getString("id"),
            rs.getString("type"),
            rs.getLong("amount"),
            rs.getObject("date", LocalDate.class).toString(),
            rs.getString("memo"),
            List.of(),
            rs.getString("wallet_id"),
            rs.getString("to_wallet_id"),
            rs.getString("category_id"),
            rs.getString("wallet_name"),
            rs.getString("wallet_color"),
            rs.getString("to_wallet_name"),
            rs.getString("category_name"),
            rs.getString("category_icon"),
            rs.getString("category_color"),
            instant(rs, "created_at").toString(),
            reason,
            reviewedAt == null ? null : reviewedAt.toString(),
            reason != null && reviewedAt == null,
            rs.getString("source_text"));
    }

    /** DATETIME(6) columns hold UTC wall-clock time. */
    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private List<TransactionRow> withTags(List<TransactionRow> rows) {
        if (rows.isEmpty()) return rows;
        Map<String, List<String>> tags = new HashMap<>();
        List<String> ids = rows.stream().map(TransactionRow::id).toList();
        for (int i = 0; i < ids.size(); i += 1000) {
            jdbc.query("""
                SELECT transaction_id, tag FROM transaction_tags
                WHERE transaction_id IN (:ids) ORDER BY transaction_id, position
                """, Map.of("ids", ids.subList(i, Math.min(ids.size(), i + 1000))), rs -> {
                tags.computeIfAbsent(rs.getString("transaction_id"), k -> new ArrayList<>()).add(rs.getString("tag"));
            });
        }
        if (tags.isEmpty()) return rows;
        return rows.stream().map(r -> tags.containsKey(r.id()) ? r.withTags(tags.get(r.id())) : r).toList();
    }

    public long countPending(String userId) {
        Long n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM transactions WHERE user_id = :userId AND review_pending = TRUE",
            Map.of("userId", userId), Long.class);
        return n == null ? 0 : n;
    }

    // ───────────────────────── Sums ─────────────────────────

    private static final String SUM_INCOME = "COALESCE(SUM(CASE WHEN type = 'income' THEN amount END), 0)";
    private static final String SUM_EXPENSE = "COALESCE(SUM(CASE WHEN type = 'expense' THEN amount END), 0)";
    private static final String NET_FLOW =
        "COALESCE(SUM(CASE WHEN type = 'income' THEN amount WHEN type = 'expense' THEN -amount ELSE 0 END), 0)";

    private static MapSqlParameterSource range(String userId, LocalDate from, LocalDate toExclusive) {
        return new MapSqlParameterSource("userId", userId).addValue("from", from).addValue("to", toExclusive);
    }

    public Totals totals(String userId, LocalDate from, LocalDate toExclusive) {
        return jdbc.queryForObject(
            "SELECT " + SUM_INCOME + " AS income, " + SUM_EXPENSE + " AS expense FROM transactions"
                + " WHERE user_id = :userId AND date >= :from AND date < :to",
            range(userId, from, toExclusive),
            (rs, i) -> new Totals(rs.getLong("income"), rs.getLong("expense")));
    }

    /** One type's records grouped by category, biggest first. A null category is 미분류. */
    public List<CategoryTotal> totalsByCategory(String userId, TxnType type, LocalDate from, LocalDate toExclusive) {
        return jdbc.query("""
            SELECT t.category_id, c.name, c.icon, c.color, SUM(t.amount) AS total, COUNT(*) AS cnt
            FROM transactions t LEFT JOIN categories c ON c.id = t.category_id
            WHERE t.user_id = :userId AND t.type = :type AND t.date >= :from AND t.date < :to
            GROUP BY t.category_id, c.name, c.icon, c.color
            ORDER BY total DESC, cnt DESC, t.category_id
            """, range(userId, from, toExclusive).addValue("type", type.value()), (rs, i) -> new CategoryTotal(
            rs.getString("category_id"),
            rs.getString("name"),
            rs.getString("icon"),
            rs.getString("color"),
            rs.getLong("total"),
            rs.getLong("cnt")));
    }

    /** Income and expense per month ("YYYY-MM"), months without records left out. */
    public Map<String, Totals> totalsByMonth(String userId, LocalDate from, LocalDate toExclusive) {
        Map<String, Totals> out = new LinkedHashMap<>();
        jdbc.query("SELECT DATE_FORMAT(date, '%Y-%m') AS month, " + SUM_INCOME + " AS income, " + SUM_EXPENSE
                + " AS expense FROM transactions WHERE user_id = :userId AND date >= :from AND date < :to"
                + " GROUP BY month ORDER BY month",
            range(userId, from, toExclusive),
            rs -> {
                out.put(rs.getString("month"), new Totals(rs.getLong("income"), rs.getLong("expense")));
            });
        return out;
    }

    /** Income and expense per day, days without records left out. */
    public Map<LocalDate, Totals> totalsByDay(String userId, LocalDate from, LocalDate toExclusive) {
        Map<LocalDate, Totals> out = new HashMap<>();
        jdbc.query("SELECT date, " + SUM_INCOME + " AS income, " + SUM_EXPENSE + " AS expense FROM transactions"
                + " WHERE user_id = :userId AND date >= :from AND date < :to GROUP BY date",
            range(userId, from, toExclusive),
            rs -> {
                out.put(rs.getObject("date", LocalDate.class), new Totals(rs.getLong("income"), rs.getLong("expense")));
            });
        return out;
    }

    /** Income − expense per month from `from` on (no upper bound: records dated ahead count too). */
    public Map<String, Long> netFlowByMonth(String userId, LocalDate from) {
        Map<String, Long> out = new HashMap<>();
        jdbc.query("SELECT DATE_FORMAT(date, '%Y-%m') AS month, " + NET_FLOW + " AS net FROM transactions"
                + " WHERE user_id = :userId AND date >= :from GROUP BY month",
            new MapSqlParameterSource("userId", userId).addValue("from", from),
            rs -> {
                out.put(rs.getString("month"), rs.getLong("net"));
            });
        return out;
    }

    /** Income − expense of every record dated before `before`. */
    public long netFlowBefore(String userId, LocalDate before) {
        Long net = jdbc.queryForObject(
            "SELECT " + NET_FLOW + " FROM transactions WHERE user_id = :userId AND date < :before",
            new MapSqlParameterSource("userId", userId).addValue("before", before), Long.class);
        return net == null ? 0 : net;
    }

    /** Category id → total of its records in the range (income and expense categories alike). */
    public Map<String, Long> totalsPerCategory(String userId, LocalDate from, LocalDate toExclusive) {
        Map<String, Long> out = new LinkedHashMap<>();
        jdbc.query("""
            SELECT category_id, SUM(amount) AS total FROM transactions
            WHERE user_id = :userId AND date >= :from AND date < :to AND category_id IS NOT NULL
            GROUP BY category_id
            """, range(userId, from, toExclusive), rs -> {
            out.put(rs.getString("category_id"), rs.getLong("total"));
        });
        return out;
    }

    /** How many calendar months in the range have any record. */
    public int monthsWithRecords(String userId, LocalDate from, LocalDate toExclusive) {
        Integer n = jdbc.queryForObject("""
            SELECT COUNT(DISTINCT DATE_FORMAT(date, '%Y-%m')) FROM transactions
            WHERE user_id = :userId AND date >= :from AND date < :to
            """, range(userId, from, toExclusive), Integer.class);
        return n == null ? 0 : n;
    }
}
