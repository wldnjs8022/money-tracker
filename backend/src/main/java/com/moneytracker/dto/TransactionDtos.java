package com.moneytracker.dto;

import java.util.List;
import java.util.Map;

public final class TransactionDtos {

    private TransactionDtos() {}

    /** One record with its wallet and category, as every list returns it. */
    public record TransactionRow(
        String id,
        String type,
        long amount,
        String date,
        String memo,
        List<String> tags,
        String walletId,
        String toWalletId,
        String categoryId,
        String walletName,
        String walletColor,
        String toWalletName,
        String categoryName,
        String categoryIcon,
        String categoryColor,
        String createdAt,
        String reviewReason,
        String reviewedAt,
        boolean pending,
        String sourceText) {

        public TransactionRow withTags(List<String> tags) {
            return new TransactionRow(id, type, amount, date, memo, tags, walletId, toWalletId, categoryId, walletName,
                walletColor, toWalletName, categoryName, categoryIcon, categoryColor, createdAt, reviewReason, reviewedAt,
                pending, sourceText);
        }
    }

    /**
     * A create (with origin and sourceText) or a full edit (which ignores them). Boxed fields so a
     * missing value gets its own message instead of a parse error.
     */
    public record TransactionRequest(
        String type,
        Long amount,
        String date,
        String walletId,
        String toWalletId,
        String categoryId,
        String memo,
        List<String> tags,
        String origin,
        String sourceText) {}

    /** PATCH body: only the keys present in `patch` change (null clears). */
    public record PatchRequest(Map<String, Object> patch, Boolean confirm) {}

    /** What a delete removed, so a restore can put it back exactly. Sent back as is to restore. */
    public record DeletedTransaction(
        String id,
        String type,
        Long amount,
        String date,
        String walletId,
        String toWalletId,
        String categoryId,
        String memo,
        List<String> tags,
        String createdAt,
        String reviewReason,
        String reviewedAt,
        String sourceText) {}

    public record IdResponse(String id) {}
}
