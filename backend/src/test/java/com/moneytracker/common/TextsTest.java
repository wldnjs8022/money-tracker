package com.moneytracker.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import java.time.Duration;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class TextsTest {

    @Test
    void trimsLikeJavaScript() {
        assertThat(Texts.trim("  메모 　")).isEqualTo("메모");
        assertThat(Texts.trim("\u0001메모")).isEqualTo("\u0001메모"); // JS trim keeps control characters
        assertThat(Texts.trim(null)).isEmpty();
    }

    @Test
    void tagsLoseEveryLeadingMark() {
        assertThat(Texts.tag("여행")).isEqualTo("여행");
        assertThat(Texts.tag("##여행")).isEqualTo("여행");
        assertThat(Texts.tag(" # #　여행 1 ")).isEqualTo("여행 1");
        assertThat(Texts.tag("a#b")).isEqualTo("a#b");
        assertThat(Texts.tag("# #")).isEmpty();
    }

    /** JS `\s` per ECMA-262: WhiteSpace (TAB, VT, FF, ZWNBSP, any Zs) and LineTerminator (LF, CR, LS, PS). */
    static boolean javaScriptWhitespace(char c) {
        return c == '\t' || c == '\u000B' || c == '\f' || c == '\uFEFF' || Character.getType(c) == Character.SPACE_SEPARATOR
            || c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029';
    }

    @Test
    void whitespaceIsExactlyWhatJavaScriptCallsWhitespace() {
        Pattern whitespace = Pattern.compile(Texts.WHITESPACE_CLASS);
        for (int c = 0; c <= Character.MAX_VALUE; c++) {
            boolean js = javaScriptWhitespace((char) c);
            assertThat(Texts.isSpace((char) c)).as("isSpace U+%04X", c).isEqualTo(js);
            assertThat(whitespace.matcher(String.valueOf((char) c)).matches()).as("WHITESPACE_CLASS U+%04X", c).isEqualTo(js);
        }
    }

    @Test
    void longRunsOfSpacesTrimInLinearTime() {
        String inner = "x" + " ".repeat(200_000) + "x";
        String edges = "\u3000".repeat(200_000) + "메모" + " ".repeat(200_000);
        assertTimeout(Duration.ofMillis(500), () -> {
            assertThat(Texts.trim(inner)).isEqualTo(inner);
            assertThat(Texts.trim(edges)).isEqualTo("메모");
            assertThat(Texts.quoted("a".repeat(200_000) + "!", "은", "는")).endsWith("는");
        });
    }

    @Test
    void cutsWithoutSplittingAnEmoji() {
        assertThat(Texts.cut("ab😀", 3)).isEqualTo("ab");
        assertThat(Texts.cut("abc", 3)).isEqualTo("abc");
    }

    @Test
    void wordKeyIgnoresCaseAndSpaces() {
        assertThat(Texts.wordKey("GS 25")).isEqualTo("gs25");
    }

    @Test
    void picksTheParticleByTheFinalSound() {
        assertThat(Texts.quoted("신용카드", "을", "를")).isEqualTo("‘신용카드’를");
        assertThat(Texts.quoted("교통", "은", "는")).isEqualTo("‘교통’은");
        assertThat(Texts.quoted("29CM", "을", "를")).isEqualTo("‘29CM’을");
        assertThat(Texts.quoted("GS", "은", "는")).isEqualTo("‘GS’는");
        assertThat(Texts.quoted("카드1", "은", "는")).isEqualTo("‘카드1’은");
        assertThat(Texts.quoted("hotel", "은", "는")).isEqualTo("‘hotel’은");
        assertThat(Texts.quoted("uber", "은", "는")).isEqualTo("‘uber’는");
    }
}
