package com.moneytracker.common;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * String rules shared with the frontend. Whitespace means exactly what JavaScript's `\s` matches,
 * so a memo typed with a no-break space or pasted from a bank SMS trims and splits the same way
 * on both sides.
 */
public final class Texts {

    /** Every character JS `\s` matches, as a Java regex class. */
    public static final String WHITESPACE_CLASS =
        "[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]";

    private static final Pattern RUNS = Pattern.compile(WHITESPACE_CLASS + "+");

    private Texts() {}

    /** One character JS `\s` matches: the same set as WHITESPACE_CLASS. */
    static boolean isSpace(char c) {
        return switch (c) {
            case '\t', '\n', '\u000B', '\f', '\r', ' ', '\u00A0', '\u1680', '\u2028', '\u2029', '\u202F', '\u205F',
                 '\u3000', '\uFEFF' -> true;
            default -> c >= '\u2000' && c <= '\u200A';
        };
    }

    /**
     * JS String.prototype.trim(). Null becomes "". A plain scan, not a regex: `\s+$` backtracks
     * through every inner run of spaces, which made a long one cost quadratic time.
     */
    public static String trim(String value) {
        if (value == null) return "";
        int start = 0;
        int end = value.length();
        while (start < end && isSpace(value.charAt(start))) start++;
        while (end > start && isSpace(value.charAt(end - 1))) end--;
        return value.substring(start, end);
    }

    /** A tag without its leading # marks (##여행, # 여행), as it is stored and searched. */
    public static String tag(String value) {
        int start = 0;
        while (start < value.length() && (value.charAt(start) == '#' || isSpace(value.charAt(start)))) start++;
        return trim(value.substring(start));
    }

    /** Runs of whitespace collapsed to one space. */
    public static String collapse(String value) {
        return RUNS.matcher(value).replaceAll(" ");
    }

    /** JS `s.toLowerCase().replace(/\s+/g, "")`: how the quick-entry parser compares words. */
    public static String wordKey(String value) {
        return RUNS.matcher(value.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    /** At most `max` UTF-16 units (JS `slice(0, max)`), never splitting a surrogate pair. */
    public static String cut(String value, int max) {
        if (value.length() <= max) return value;
        int end = Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max;
        return value.substring(0, end);
    }

    /** Korean final sound of a word, as josa.ts reads it. */
    enum FinalSound { NONE, RIEUL, OTHER }

    private static final FinalSound[] DIGIT_SOUNDS = {
        FinalSound.OTHER, FinalSound.RIEUL, FinalSound.NONE, FinalSound.OTHER, FinalSound.NONE,
        FinalSound.NONE, FinalSound.OTHER, FinalSound.RIEUL, FinalSound.RIEUL, FinalSound.NONE,
    };
    static FinalSound finalSound(String word) {
        String text = trim(word);
        if (text.isEmpty()) return FinalSound.NONE;
        char last = text.charAt(text.length() - 1);
        int code = last - 0xAC00;
        if (code >= 0 && code <= 11171) {
            int jong = code % 28;
            return jong == 0 ? FinalSound.NONE : jong == 8 ? FinalSound.RIEUL : FinalSound.OTHER;
        }
        if (last >= '0' && last <= '9') return DIGIT_SOUNDS[last - '0'];
        int start = text.length();
        while (start > 0 && isAsciiLetter(text.charAt(start - 1))) start--;
        if (start == text.length()) return FinalSound.NONE;
        String letters = text.substring(start);
        if (letters.equals(letters.toUpperCase(Locale.ROOT))) {
            if (letters.endsWith("L") || letters.endsWith("R")) return FinalSound.RIEUL;
            return letters.endsWith("M") || letters.endsWith("N") ? FinalSound.OTHER : FinalSound.NONE;
        }
        String lower = letters.toLowerCase(Locale.ROOT);
        if (lower.endsWith("l")) return FinalSound.RIEUL;
        return lower.endsWith("m") || lower.endsWith("n") || lower.endsWith("ng") ? FinalSound.OTHER : FinalSound.NONE;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    /** ‘신용카드’를 / ‘29CM’을: the value in quotes, particle picked by how the value ends. */
    public static String quoted(String word, String withBatchim, String withoutBatchim) {
        return "‘" + word + "’" + (finalSound(word) == FinalSound.NONE ? withoutBatchim : withBatchim);
    }
}
