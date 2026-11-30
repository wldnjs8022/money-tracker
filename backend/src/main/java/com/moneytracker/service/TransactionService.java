package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.common.Dates;
import com.moneytracker.common.Ids;
import com.moneytracker.common.Texts;
import com.moneytracker.dto.TransactionDtos.DeletedTransaction;
import com.moneytracker.dto.TransactionDtos.TransactionRequest;
import com.moneytracker.entity.BaseEntity;
import com.moneytracker.entity.Category;
import com.moneytracker.entity.CategoryKind;
import com.moneytracker.entity.EntryOrigin;
import com.moneytracker.entity.ReviewReason;
import com.moneytracker.entity.Transaction;
import com.moneytracker.entity.TxnType;
import com.moneytracker.repository.CategoryRepository;
import com.moneytracker.repository.TransactionRepository;
import com.moneytracker.repository.WalletRepository;
import com.moneytracker.security.AuthUser;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Writes to records: create, edit, review, duplicate, delete and undo. */
@Service
public class TransactionService {

    static final String NOT_FOUND = "거래를 찾을 수 없어요.";

    private final TransactionRepository transactions;
    private final WalletRepository wallets;
    private final CategoryRepository categories;
    private final UserLock lock;
    private final Clock clock;

    public TransactionService(
        TransactionRepository transactions, WalletRepository wallets, CategoryRepository categories, UserLock lock,
        Clock clock) {
        this.transactions = transactions;
        this.wallets = wallets;
        this.categories = categories;
        this.lock = lock;
        this.clock = clock;
    }

    /** The raw fields of a record before validation. */
    record Input(
        String type,
        Long amount,
        String date,
        String walletId,
        String toWalletId,
        String categoryId,
        String memo,
        List<String> tags) {

        static Input of(TransactionRequest r) {
            return new Input(r.type(), r.amount(), r.date(), r.walletId(), r.toWalletId(), r.categoryId(), r.memo(), r.tags());
        }

        static Input of(Transaction t) {
            Transaction.Fields f = t.fields();
            return new Input(f.type().value(), f.amount(), f.date().toString(), f.walletId(), f.toWalletId(),
                f.categoryId(), f.memo(), f.tags());
        }
    }

    /**
     * Validates a record and checks that its wallets and category are the user's and fit the type.
     * Checks run in field order and the first problem wins, so the message points at one thing.
     */
    Transaction.Fields normalize(String userId, Input in) {
        TxnType type = TxnType.parse(in.type());
        if (type == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        if (in.amount() == null) throw ApiException.badRequest("금액을 입력해 주세요.");
        if (in.amount() <= 0) throw ApiException.badRequest("금액은 0보다 커야 해요.");
        if (in.amount() > Inputs.MAX_AMOUNT) throw ApiException.badRequest("금액이 너무 커요.");
        LocalDate date = Dates.parseDate(in.date());
        if (date == null) throw ApiException.badRequest("날짜가 올바르지 않아요.");
        String walletId = Ids.normalize(in.walletId());
        if (walletId == null) throw ApiException.badRequest("계좌를 선택해 주세요.");
        String toWalletId = null;
        if (in.toWalletId() != null) {
            toWalletId = Ids.normalize(in.toWalletId());
            if (toWalletId == null) throw ApiException.badRequest("받는 계좌를 선택해 주세요.");
        }
        String categoryId = null;
        if (in.categoryId() != null) {
            categoryId = Ids.normalize(in.categoryId());
            if (categoryId == null) throw ApiException.badRequest(CategoryService.NOT_FOUND);
        }
        String memo = Texts.trim(in.memo());
        if (memo.length() > 200) throw ApiException.badRequest("메모는 200자까지 쓸 수 있어요.");
        List<String> rawTags = Inputs.words(in.tags(), 30, 10, "태그는 30자까지 쓸 수 있어요.", "태그는 10개까지 달 수 있어요.");

        boolean transfer = type == TxnType.TRANSFER;
        if (transfer) {
            if (toWalletId == null) throw ApiException.badRequest("받는 계좌를 선택해 주세요.");
            if (toWalletId.equals(walletId)) throw ApiException.badRequest("같은 계좌로는 이체할 수 없어요.");
        }

        Set<String> walletIds = transfer ? Set.of(walletId, toWalletId) : Set.of(walletId);
        if (wallets.countByUserIdAndIdIn(userId, walletIds) != walletIds.size()) {
            throw ApiException.badRequest(WalletService.NOT_FOUND);
        }

        String keptCategory = null;
        if (!transfer && categoryId != null) {
            Category category = categories.findByIdAndUserId(categoryId, userId)
                .orElseThrow(() -> ApiException.badRequest(CategoryService.NOT_FOUND));
            CategoryKind expected = type == TxnType.INCOME ? CategoryKind.INCOME : CategoryKind.EXPENSE;
            if (category.getKind() != expected) throw ApiException.badRequest("수입/지출 종류와 카테고리가 맞지 않아요.");
            keptCategory = categoryId;
        }

        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (String tag : rawTags) {
            String t = Texts.tag(tag); // every leading #, so a stored tag stays as it is
            if (!t.isEmpty()) tags.add(t);
        }

        return new Transaction.Fields(type, in.amount(), date, walletId, transfer ? toWalletId : null, keptCategory,
            memo, List.copyOf(tags));
    }

    private Transaction owned(AuthUser user, String id) {
        String txnId = Ids.normalize(id);
        if (txnId == null) throw ApiException.notFound(NOT_FOUND);
        return transactions.findByIdAndUserId(txnId, user.id()).orElseThrow(() -> ApiException.notFound(NOT_FOUND));
    }

    /**
     * A new record. The server decides whether it needs review from where it came from (ReviewRules):
     * a categorized quick-entry expense whose first memo word the user never recorded before is a 새 곳
     * (an AI one is `ai` first). Keys compare exactly; the column has a binary collation.
     */
    @Transactional
    public String create(AuthUser user, TransactionRequest in) {
        lock.acquire(user);
        Transaction.Fields v = normalize(user.id(), Input.of(in));
        EntryOrigin origin = in.origin() == null ? EntryOrigin.FORM : EntryOrigin.parse(in.origin());
        if (origin == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        // Provenance only: a long line is cut rather than blocking the save.
        String sourceText = Texts.cut(Texts.trim(in.sourceText()), 200);

        ReviewReason reason = ReviewRules.derive(origin, v.type(), v.categoryId(), false);
        String place = ReviewRules.placeKey(v.memo());
        if (reason == null && origin != EntryOrigin.FORM && v.type() == TxnType.EXPENSE && !place.isEmpty()) {
            boolean seen = transactions.existsByUserIdAndPlaceKey(user.id(), place);
            reason = ReviewRules.derive(origin, v.type(), v.categoryId(), !seen);
        }

        Transaction t = Transaction.create(user.id(), v, reason, sourceText);
        transactions.save(t);
        return t.getId();
    }

    /** Full edit from the form dialog. Saving a pending record also confirms it. */
    @Transactional
    public void update(AuthUser user, String id, TransactionRequest in) {
        lock.acquire(user);
        Transaction t = owned(user, id);
        Transaction.Fields v = normalize(user.id(), Input.of(in));
        t.apply(v);
        t.markReviewed(BaseEntity.now());
    }

    /**
     * Changes some fields (the inline detail editor), validated like a full save. Only keys present
     * change (the type never does); null clears. Picking a category, or `confirm`, also confirms a
     * pending record.
     */
    @Transactional
    public void patch(AuthUser user, String id, Map<String, Object> patch, boolean confirm) {
        if (patch == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        lock.acquire(user);
        Transaction t = owned(user, id);
        Input stored = Input.of(t);
        Input merged = new Input(
            stored.type(),
            patch.containsKey("amount") ? amountOf(patch.get("amount")) : stored.amount(),
            patch.containsKey("date") ? stringOf(patch.get("date")) : stored.date(),
            patch.containsKey("walletId") ? stringOf(patch.get("walletId")) : stored.walletId(),
            patch.containsKey("toWalletId") ? stringOf(patch.get("toWalletId")) : stored.toWalletId(),
            patch.containsKey("categoryId") ? stringOf(patch.get("categoryId")) : stored.categoryId(),
            patch.containsKey("memo") ? stringOf(patch.get("memo")) : stored.memo(),
            patch.containsKey("tags") ? tagsOf(patch.get("tags")) : stored.tags());
        Transaction.Fields v = normalize(user.id(), merged);
        t.apply(v);
        if (confirm || patch.get("categoryId") instanceof String) t.markReviewed(BaseEntity.now());
    }

    /**
     * A JSON whole number, as POST and PUT read one. A fraction or a string is refused, and a number
     * past the long range is pinned to its end so normalize() calls it too big (or not positive)
     * instead of wrapping around.
     */
    private static Long amountOf(Object value) {
        if (value == null) return null;
        if (value instanceof Integer || value instanceof Long) return ((Number) value).longValue();
        if (value instanceof BigInteger big) return big.signum() > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
        throw ApiException.badRequest(Inputs.CHECK_INPUT);
    }

    private static String stringOf(Object value) {
        if (value == null) return null;
        if (value instanceof String s) return s;
        throw ApiException.badRequest(Inputs.CHECK_INPUT);
    }

    private static List<String> tagsOf(Object value) {
        if (value == null) return List.of();
        if (!(value instanceof List<?> list)) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            if (!(o instanceof String s)) throw ApiException.badRequest(Inputs.CHECK_INPUT);
            out.add(s);
        }
        return out;
    }

    /** Marks a pending record as reviewed. Confirming one that isn't pending is a no-op. */
    @Transactional
    public void confirm(AuthUser user, String id) {
        String txnId = Ids.normalize(id);
        if (txnId == null) throw ApiException.notFound(NOT_FOUND);
        lock.acquire(user);
        int updated = transactions.confirmIfPending(txnId, user.id(), BaseEntity.now());
        if (updated == 0 && transactions.findByIdAndUserId(txnId, user.id()).isEmpty()) {
            throw ApiException.notFound(NOT_FOUND);
        }
    }

    /** Undo of confirm: puts the record back in the review queue. */
    @Transactional
    public void unconfirm(AuthUser user, String id) {
        lock.acquire(user);
        owned(user, id).unconfirm();
    }

    /** Copies a record into a new one dated today. The copy never needs review. */
    @Transactional
    public String duplicate(AuthUser user, String id) {
        lock.acquire(user);
        Transaction source = owned(user, id);
        Input in = Input.of(source);
        Transaction.Fields v = normalize(user.id(), new Input(in.type(), in.amount(), Dates.today(clock).toString(),
            in.walletId(), in.toWalletId(), in.categoryId(), in.memo(), in.tags()));
        Transaction copy = Transaction.create(user.id(), v, null, "");
        transactions.save(copy);
        return copy.getId();
    }

    /** Returns what was deleted, so the client can offer 되돌리기 (restore). */
    @Transactional
    public DeletedTransaction delete(AuthUser user, String id) {
        lock.acquire(user);
        Transaction t = owned(user, id);
        DeletedTransaction snapshot = new DeletedTransaction(
            t.getId(),
            t.getType().value(),
            t.getAmount(),
            t.getDate().toString(),
            t.getWalletId(),
            t.getToWalletId(),
            t.getCategoryId(),
            t.getMemo(),
            List.copyOf(t.getTags()),
            t.getCreatedAt().toString(),
            t.getReviewReason() == null ? null : t.getReviewReason().value(),
            t.getReviewedAt() == null ? null : t.getReviewedAt().toString(),
            t.getSourceText());
        transactions.delete(t);
        return snapshot;
    }

    /**
     * Undo of delete. Re-validates ownership like any save, then puts the record back with the same
     * id, creation time, review state and source line, so it lands where it was.
     */
    @Transactional
    public String restore(AuthUser user, DeletedTransaction s) {
        String invalid = "되돌릴 기록이 올바르지 않아요.";
        if (s == null) throw ApiException.badRequest(invalid);
        lock.acquire(user);
        String id = Ids.normalize(s.id());
        Instant createdAt = parseInstant(s.createdAt());
        ReviewReason reason = s.reviewReason() == null ? null : ReviewReason.parse(s.reviewReason());
        Instant reviewedAt = s.reviewedAt() == null ? null : parseInstant(s.reviewedAt());
        String sourceText = s.sourceText();
        if (id == null || createdAt == null || (s.reviewReason() != null && reason == null)
            || (s.reviewedAt() != null && reviewedAt == null) || sourceText == null || sourceText.length() > 200) {
            throw ApiException.badRequest(invalid);
        }
        Transaction.Fields v = normalize(user.id(), new Input(s.type(), s.amount(), s.date(), s.walletId(),
            s.toWalletId(), s.categoryId(), s.memo(), s.tags()));
        if (transactions.existsById(id)) throw ApiException.conflict("이미 되돌린 기록이에요.");
        Transaction t = Transaction.restore(id, user.id(), v, reason, reviewedAt, sourceText, createdAt);
        transactions.save(t);
        return t.getId();
    }

    /**
     * An ISO-8601 timestamp in the years the app takes (Dates.MIN_YEAR..MAX_YEAR, UTC), or null. It is
     * cut to microseconds first, as DATETIME(6) keeps it: MySQL would round a 7th digit, which could
     * carry 2999-12-31T23:59:59.9999999Z past the check into the year 3000.
     */
    private static Instant parseInstant(String value) {
        if (value == null) return null;
        try {
            Instant parsed = OffsetDateTime.parse(value).toInstant().truncatedTo(ChronoUnit.MICROS);
            int year = parsed.atZone(ZoneOffset.UTC).getYear();
            return year < Dates.MIN_YEAR || year > Dates.MAX_YEAR ? null : parsed;
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
