package com.moneytracker.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.moneytracker.entity.EntryOrigin;
import com.moneytracker.entity.ReviewReason;
import com.moneytracker.entity.TxnType;
import org.junit.jupiter.api.Test;

class ReviewRulesTest {

    @Test
    void transfersNeverNeedReview() {
        assertThat(ReviewRules.derive(EntryOrigin.AI, TxnType.TRANSFER, null, true)).isNull();
    }

    @Test
    void missingCategoryWinsOverEverythingElse() {
        assertThat(ReviewRules.derive(EntryOrigin.FORM, TxnType.EXPENSE, null, false)).isEqualTo(ReviewReason.UNCATEGORIZED);
        assertThat(ReviewRules.derive(EntryOrigin.AI, TxnType.INCOME, null, true)).isEqualTo(ReviewReason.UNCATEGORIZED);
    }

    @Test
    void aiDraftsComeBeforeNewPlaces() {
        assertThat(ReviewRules.derive(EntryOrigin.AI, TxnType.EXPENSE, "c", true)).isEqualTo(ReviewReason.AI);
        assertThat(ReviewRules.derive(EntryOrigin.QUICK, TxnType.EXPENSE, "c", true)).isEqualTo(ReviewReason.NEW_PLACE);
        assertThat(ReviewRules.derive(EntryOrigin.QUICK, TxnType.EXPENSE, "c", false)).isNull();
        assertThat(ReviewRules.derive(EntryOrigin.FORM, TxnType.EXPENSE, "c", true)).isNull();
    }

    @Test
    void placeKeyIsTheFirstWordLowercased() {
        assertThat(ReviewRules.placeKey("쿠팡 생필품")).isEqualTo("쿠팡");
        assertThat(ReviewRules.placeKey("  Starbucks   Latte ")).isEqualTo("starbucks");
        assertThat(ReviewRules.placeKey("")).isEmpty();
        assertThat(ReviewRules.placeKey("   ")).isEmpty();
        assertThat(ReviewRules.placeKey(null)).isEmpty();
    }

    @Test
    void placeKeySplitsOnExactlyWhatJavaScriptCallsWhitespace() {
        // No-break, ideographic and line-separator spaces split like a plain space (JS \s matches them)
        for (String space : new String[] {" ", "　", " ", " ", "﻿", "\t", "\u000B"}) {
            assertThat(ReviewRules.placeKey("다이소" + space + "수납함")).isEqualTo("다이소");
            assertThat(ReviewRules.placeKey(space + "다이소 수납함")).isEqualTo("다이소");
        }
        // A zero-width space is not whitespace in JS, so it stays part of the word
        assertThat(ReviewRules.placeKey("다이소​수납함")).isEqualTo("다이소​수납함");
    }

    @Test
    void placeKeyFitsItsColumnEvenWhenLowercasingGrowsIt() {
        // 'İ' lowercases to 'i' + a combining dot: 150 of them would be 300 characters
        assertThat(ReviewRules.placeKey("İ".repeat(150))).hasSize(200);
    }
}
