package com.moneytracker.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.moneytracker.dto.AiDtos.KeywordSuggestion;
import com.moneytracker.dto.AiDtos.ParsedEntry;
import com.moneytracker.service.AiNormalizer.CategoryRef;
import com.moneytracker.service.AiNormalizer.RawSuggestion;
import com.moneytracker.service.AiNormalizer.RawTransaction;
import com.moneytracker.service.AiNormalizer.Refs;
import com.moneytracker.service.AiNormalizer.WalletRef;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AiNormalizerTest {

    static final LocalDate TODAY = LocalDate.parse("2026-11-13");

    static final Refs REFS;

    static {
        Map<String, WalletRef> wallets = new LinkedHashMap<>();
        wallets.put("W1", new WalletRef("w-cash", "cash"));
        wallets.put("W2", new WalletRef("w-bank", "bank"));
        wallets.put("W3", new WalletRef("w-card", "card"));
        Map<String, CategoryRef> categories = new LinkedHashMap<>();
        categories.put("C1", new CategoryRef("c-food", "expense", "식비", List.of("점심", "김밥")));
        categories.put("C2", new CategoryRef("c-cafe", "expense", "카페·간식", List.of("커피", "Kim Bap")));
        categories.put("C3", new CategoryRef("c-salary", "income", "급여", List.of("월급")));
        REFS = new Refs(wallets, categories);
    }

    static RawTransaction raw(String type, double amount, String date, String wallet, String toWallet, String category) {
        return new RawTransaction(type, amount, date, wallet, toWallet, category, "점심", List.of());
    }

    @Test
    void mapsRefsToIds() {
        List<ParsedEntry> out = AiNormalizer.transactions(
            List.of(raw("expense", 12000, "2026-11-13", "W3", null, "C1")), REFS, TODAY, "w-card");
        assertThat(out).singleElement().satisfies(t -> {
            assertThat(t.type()).isEqualTo("expense");
            assertThat(t.amount()).isEqualTo(12000L);
            assertThat(t.walletId()).isEqualTo("w-card");
            assertThat(t.categoryId()).isEqualTo("c-food");
        });
    }

    @Test
    void dropsACategoryOfTheWrongKindAndFillsTheDefaultWallet() {
        ParsedEntry t = AiNormalizer.transactions(
            List.of(raw("expense", 3000, "2026-11-13", null, null, "C3")), REFS, TODAY, "w-card").getFirst();
        assertThat(t.walletId()).isEqualTo("w-card");
        assertThat(t.categoryId()).isNull();
    }

    @Test
    void usesTheBankAccountForIncomeWithoutAWallet() {
        ParsedEntry t = AiNormalizer.transactions(
            List.of(raw("income", 3_200_000, "2026-11-13", null, null, "C3")), REFS, TODAY, "w-card").getFirst();
        assertThat(t.walletId()).isEqualTo("w-bank");
        assertThat(t.categoryId()).isEqualTo("c-salary");
    }

    @Test
    void dropsInvalidAmountsAndBrokenTransfersAndClampsFutureDates() {
        List<ParsedEntry> out = AiNormalizer.transactions(List.of(
            raw("expense", 0, "2026-11-13", "W3", null, "C1"),
            raw("transfer", 5000, "2026-11-13", "W2", "W2", null),
            raw("transfer", 5000, "2026-11-13", "W2", "W1", "C1"),
            raw("expense", 4500.4, "2027-01-01", "W1", null, "C2")), REFS, TODAY, "w-card");
        assertThat(out).hasSize(2);
        assertThat(out.get(0).type()).isEqualTo("transfer");
        assertThat(out.get(0).walletId()).isEqualTo("w-bank");
        assertThat(out.get(0).toWalletId()).isEqualTo("w-cash");
        assertThat(out.get(0).categoryId()).isNull();
        assertThat(out.get(1).amount()).isEqualTo(4500L);
        assertThat(out.get(1).date()).isEqualTo("2026-11-13");
    }

    @Test
    void cleansTagsAndMemo() {
        ParsedEntry t = AiNormalizer.transactions(List.of(new RawTransaction(
            "expense", 1000.0, "2026-11-13", "W1", null, "C1", "  편의점  ", List.of("#출장", "출장", ""))), REFS, TODAY, null)
            .getFirst();
        assertThat(t.memo()).isEqualTo("편의점");
        assertThat(t.tags()).containsExactly("출장");
    }

    @Test
    void keepsNewWordsForRealCategoriesOnly() {
        List<KeywordSuggestion> out = AiNormalizer.suggestions(List.of(
            new RawSuggestion("C2", "메가커피"),
            new RawSuggestion("C1", "김밥"), // already a keyword
            new RawSuggestion("C9", "마라탕"), // unknown ref
            new RawSuggestion("C1", "4500"), // numbers aren't keywords
            new RawSuggestion("C2", "메가커피")), REFS); // duplicate
        assertThat(out).containsExactly(new KeywordSuggestion("c-cafe", "카페·간식", "메가커피"));
    }

    @Test
    void dropsAWordAnotherCategoryOwnsAsAKeywordOrAName() {
        List<KeywordSuggestion> out = AiNormalizer.suggestions(List.of(
            new RawSuggestion("C2", "점심"), // 식비's keyword
            new RawSuggestion("C1", "kimbap"), // case and spaces don't count
            new RawSuggestion("C1", "카페·간식"), // another category's name
            new RawSuggestion("C1", "국밥"),
            new RawSuggestion("C1", "제육"),
            new RawSuggestion("C1", "돈까스"),
            new RawSuggestion("C1", "라멘")), REFS); // at most three
        assertThat(out).extracting(KeywordSuggestion::keyword).containsExactly("국밥", "제육", "돈까스");
    }
}
