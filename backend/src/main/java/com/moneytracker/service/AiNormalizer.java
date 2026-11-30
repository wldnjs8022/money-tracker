package com.moneytracker.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.moneytracker.common.Dates;
import com.moneytracker.common.Texts;
import com.moneytracker.dto.AiDtos.KeywordSuggestion;
import com.moneytracker.dto.AiDtos.ParsedEntry;
import com.moneytracker.entity.TxnType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns the model's answer back into safe transaction drafts. The schema already limits wallets and
 * categories to the short refs (W1, C3) the model was shown; this still re-checks kinds, amounts,
 * dates and transfer shape, and drops anything that can't be saved. No I/O, so tests cover it
 * without calling the API (port of normalizeAiTransactions in the old ai-entry.ts).
 */
public final class AiNormalizer {

    private static final Pattern DIGIT = Pattern.compile("\\d");

    private AiNormalizer() {}

    /** What the model returns per transaction. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawTransaction(
        String type, Double amount, String date, String wallet, String toWallet, String category, String memo,
        List<String> tags) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RawSuggestion(String category, String keyword) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Output(List<RawTransaction> transactions, List<RawSuggestion> keywordSuggestions, String note) {}

    public record WalletRef(String id, String kind) {}

    public record CategoryRef(String id, String kind, String name, List<String> keywords) {}

    /** Ref → wallet / category, in the order the model saw them (LinkedHashMap). */
    public record Refs(Map<String, WalletRef> wallets, Map<String, CategoryRef> categories) {}

    public static List<ParsedEntry> transactions(
        List<RawTransaction> raw, Refs refs, LocalDate today, String defaultWalletId) {
        if (raw == null) return List.of();
        String firstBank = refs.wallets().values().stream()
            .filter(w -> w.kind().equals("bank")).map(WalletRef::id).findFirst().orElse(null);
        List<ParsedEntry> out = new ArrayList<>();
        for (RawTransaction t : raw.subList(0, Math.min(20, raw.size()))) {
            TxnType type = TxnType.parse(t.type());
            if (type == null || t.amount() == null || !Double.isFinite(t.amount())) continue;
            long amount = Math.round(t.amount());
            if (amount <= 0 || amount > 1_000_000_000_000L) continue;

            LocalDate parsed = Dates.parseDate(t.date());
            String date = (parsed != null && !parsed.isAfter(today) ? parsed : today).toString();
            WalletRef wallet = t.wallet() == null ? null : refs.wallets().get(t.wallet());

            if (type == TxnType.TRANSFER) {
                WalletRef to = t.toWallet() == null ? null : refs.wallets().get(t.toWallet());
                if (wallet == null || to == null || wallet.id().equals(to.id())) continue; // two different wallets
                out.add(new ParsedEntry("transfer", amount, date, wallet.id(), to.id(), null, memo(t), tags(t)));
                continue;
            }

            String walletId = wallet != null
                ? wallet.id()
                : type == TxnType.INCOME ? (firstBank != null ? firstBank : defaultWalletId) : defaultWalletId;
            if (walletId == null) continue;

            CategoryRef category = t.category() == null ? null : refs.categories().get(t.category());
            String categoryId = category != null && category.kind().equals(type.value()) ? category.id() : null;
            out.add(new ParsedEntry(type.value(), amount, date, walletId, null, categoryId, memo(t), tags(t)));
        }
        return out;
    }

    private static String memo(RawTransaction t) {
        return Texts.cut(Texts.trim(t.memo()), 200);
    }

    private static List<String> tags(RawTransaction t) {
        if (t.tags() == null) return List.of();
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (String tag : t.tags()) {
            if (tag == null) continue;
            String x = Texts.trim(tag.startsWith("#") ? tag.substring(1) : tag);
            if (!x.isEmpty() && x.length() <= 30) tags.add(x);
        }
        return tags.stream().limit(10).toList();
    }

    /**
     * Keeps suggestions that point at a real category and that no category already owns, as a keyword
     * or as its name. A word another category owns would tie in the parser, so it is dropped, not moved.
     */
    public static List<KeywordSuggestion> suggestions(List<RawSuggestion> raw, Refs refs) {
        if (raw == null) return List.of();
        Set<String> owned = new HashSet<>();
        for (CategoryRef c : refs.categories().values()) {
            owned.add(Texts.wordKey(c.name()));
            c.keywords().forEach(k -> owned.add(Texts.wordKey(k)));
        }
        Set<String> seen = new HashSet<>();
        List<KeywordSuggestion> out = new ArrayList<>();
        for (RawSuggestion s : raw) {
            CategoryRef category = s.category() == null ? null : refs.categories().get(s.category());
            String keyword = Texts.trim(s.keyword());
            if (category == null || keyword.isEmpty() || keyword.length() > 30 || DIGIT.matcher(keyword).find()) continue;
            String key = Texts.wordKey(keyword);
            if (owned.contains(key) || !seen.add(key)) continue;
            out.add(new KeywordSuggestion(category.id(), category.name(), keyword));
            if (out.size() == 3) break;
        }
        return out;
    }
}
