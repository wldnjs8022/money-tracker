package com.moneytracker.dto;

import java.util.List;

public final class AiDtos {

    private AiDtos() {}

    public record AiParseRequest(String text) {}

    /** One transaction draft, the same shape as the rule parser's QEResult. */
    public record ParsedEntry(
        String type,
        Long amount,
        String date,
        String walletId,
        String toWalletId,
        String categoryId,
        String memo,
        List<String> tags) {}

    public record KeywordSuggestion(String categoryId, String categoryName, String keyword) {}

    public record AiParseResult(List<ParsedEntry> transactions, List<KeywordSuggestion> suggestions, String note) {}
}
