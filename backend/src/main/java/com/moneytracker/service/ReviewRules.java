package com.moneytracker.service;

import com.moneytracker.common.Texts;
import com.moneytracker.entity.EntryOrigin;
import com.moneytracker.entity.ReviewReason;
import com.moneytracker.entity.TxnType;
import java.util.Locale;

/**
 * The review queue (확인할 것): records the app filed on its own get one look from the user.
 * A record is pending while it has a review reason and no reviewedAt. The reason stays after review
 * so the detail pane can still say why the record was flagged.
 */
public final class ReviewRules {

    private ReviewRules() {}

    /**
     * Why a new record needs a look, or null when it doesn't.
     * Priority: no category > filed by AI > a place the user hasn't recorded before.
     * Transfers never need review, and form entries only ever get "uncategorized".
     */
    public static ReviewReason derive(EntryOrigin origin, TxnType type, String categoryId, boolean isNewPlace) {
        if (type == TxnType.TRANSFER) return null;
        if (categoryId == null) return ReviewReason.UNCATEGORIZED;
        if (origin == EntryOrigin.AI) return ReviewReason.AI;
        if (origin == EntryOrigin.QUICK && isNewPlace) return ReviewReason.NEW_PLACE;
        return null;
    }

    /**
     * The "place" a memo names: its first word, lowercased ("쿠팡 생필품" → "쿠팡").
     * An empty memo has no place, so it is never a new one. Same rule as placeKey() in the
     * frontend's review.ts: whitespace is exactly what JS `\s` matches. The database compares keys
     * exactly (binary collation), so this lowercasing is the only folding. Lowercasing can grow a
     * word ('İ' becomes two characters), so the key is cut to fit its 200-character column.
     */
    public static String placeKey(String memo) {
        String collapsed = Texts.collapse(memo == null ? "" : memo);
        // After collapsing, at most one space is left at each end: that is all JS trim() removes here.
        if (collapsed.startsWith(" ")) collapsed = collapsed.substring(1);
        if (collapsed.endsWith(" ")) collapsed = collapsed.substring(0, collapsed.length() - 1);
        int space = collapsed.indexOf(' ');
        String first = space < 0 ? collapsed : collapsed.substring(0, space);
        return Texts.cut(first.toLowerCase(Locale.ROOT), 200);
    }
}
