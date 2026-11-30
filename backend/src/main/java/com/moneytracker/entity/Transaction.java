package com.moneytracker.entity;

import com.moneytracker.common.Ids;
import com.moneytracker.service.ReviewRules;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * One record (기록). Amounts are positive won; the type decides the direction. A transfer has a
 * destination wallet and no category. A record the app filed on its own carries a review reason
 * and is pending until reviewedAt is set; the reason stays after review.
 */
@Entity
@Table(name = "transactions")
public class Transaction extends BaseEntity {

    @Column(name = "user_id", nullable = false, length = 36)
    private String userId;

    @Convert(converter = TxnType.JpaConverter.class)
    @Column(nullable = false, length = 10)
    private TxnType type;

    @Column(nullable = false)
    private long amount;

    @Column(nullable = false)
    private LocalDate date;

    @Column(name = "wallet_id", nullable = false, length = 36)
    private String walletId;

    @Column(name = "to_wallet_id", length = 36)
    private String toWalletId;

    @Column(name = "category_id", length = 36)
    private String categoryId;

    @Column(nullable = false, length = 200)
    private String memo = "";

    /** ReviewRules.placeKey(memo), kept in step with the memo for the 새 곳 lookup. */
    @Column(name = "place_key", nullable = false, length = 200)
    private String placeKey = "";

    @Convert(converter = ReviewReason.JpaConverter.class)
    @Column(name = "review_reason", length = 16)
    private ReviewReason reviewReason;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "source_text", nullable = false, length = 200)
    private String sourceText = "";

    @ElementCollection
    @CollectionTable(name = "transaction_tags", joinColumns = @JoinColumn(name = "transaction_id"))
    @OrderColumn(name = "position")
    @Column(name = "tag", nullable = false, length = 30)
    private List<String> tags = new ArrayList<>();

    protected Transaction() {}

    private Transaction(String id) {
        super(id);
    }

    /** The validated fields of a record, as TransactionService.normalize returns them. */
    public record Fields(
        TxnType type,
        long amount,
        LocalDate date,
        String walletId,
        String toWalletId,
        String categoryId,
        String memo,
        List<String> tags) {}

    public static Transaction create(String userId, Fields fields, ReviewReason reviewReason, String sourceText) {
        return create(Ids.newId(), userId, fields, reviewReason, null, sourceText, null);
    }

    /** A new record with a given creation time (the demo seed lines records up like one batch). */
    public static Transaction createAt(
        String userId, Fields fields, ReviewReason reviewReason, String sourceText, Instant createdAt) {
        return create(Ids.newId(), userId, fields, reviewReason, null, sourceText, createdAt);
    }

    /** Undo of a delete: the same id, creation time, review state and source line. */
    public static Transaction restore(
        String id, String userId, Fields fields, ReviewReason reviewReason, Instant reviewedAt, String sourceText,
        Instant createdAt) {
        return create(id, userId, fields, reviewReason, reviewedAt, sourceText, createdAt);
    }

    private static Transaction create(
        String id, String userId, Fields fields, ReviewReason reviewReason, Instant reviewedAt, String sourceText,
        Instant createdAt) {
        Transaction t = new Transaction(id);
        t.userId = userId;
        t.apply(fields);
        t.reviewReason = reviewReason;
        t.reviewedAt = reviewReason == null ? null : reviewedAt;
        t.sourceText = sourceText;
        if (createdAt != null) t.setCreatedAt(createdAt);
        return t;
    }

    public void apply(Fields fields) {
        this.type = fields.type();
        this.amount = fields.amount();
        this.date = fields.date();
        this.walletId = fields.walletId();
        this.toWalletId = fields.toWalletId();
        this.categoryId = fields.categoryId();
        this.memo = fields.memo();
        this.placeKey = ReviewRules.placeKey(fields.memo());
        this.tags.clear();
        this.tags.addAll(fields.tags());
    }

    public Fields fields() {
        return new Fields(type, amount, date, walletId, toWalletId, categoryId, memo, List.copyOf(tags));
    }

    public boolean isPending() {
        return reviewReason != null && reviewedAt == null;
    }

    /** Saving a flagged record counts as reviewing it; an already reviewed one keeps its time. */
    public void markReviewed(Instant now) {
        if (reviewReason != null && reviewedAt == null) reviewedAt = now;
    }

    /** Puts a reviewed record back in the queue (undo of a confirm). */
    public void unconfirm() {
        reviewedAt = null;
    }

    public String getUserId() {
        return userId;
    }

    public TxnType getType() {
        return type;
    }

    public long getAmount() {
        return amount;
    }

    public LocalDate getDate() {
        return date;
    }

    public String getWalletId() {
        return walletId;
    }

    public String getToWalletId() {
        return toWalletId;
    }

    public String getCategoryId() {
        return categoryId;
    }

    public String getMemo() {
        return memo;
    }

    public ReviewReason getReviewReason() {
        return reviewReason;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public String getSourceText() {
        return sourceText;
    }

    public List<String> getTags() {
        return tags;
    }
}
