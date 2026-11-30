package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.common.Texts;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** Small validation helpers shared by the services. Messages are what the user sees. */
final class Inputs {

    static final String CHECK_INPUT = "입력값을 확인해 주세요.";
    static final long MAX_AMOUNT = 10_000_000_000_000L; // 1e13 won

    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    private Inputs() {}

    static String name(String raw, int max) {
        String name = Texts.trim(raw);
        if (name.isEmpty()) throw ApiException.badRequest("이름을 입력해 주세요.");
        if (name.length() > max) throw ApiException.badRequest("이름은 " + max + "자까지 쓸 수 있어요.");
        return name;
    }

    static String color(String raw, String fallback) {
        if (raw == null) return fallback;
        if (!HEX_COLOR.matcher(raw).matches()) throw ApiException.badRequest(CHECK_INPUT);
        return raw;
    }

    /** Each trimmed word 1..maxLength, at most maxCount, duplicates dropped (first one wins). */
    static List<String> words(List<String> raw, int maxLength, int maxCount, String tooLong, String tooMany) {
        if (raw == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String word : raw) {
            String w = Texts.trim(word);
            if (w.isEmpty()) throw ApiException.badRequest(CHECK_INPUT);
            if (w.length() > maxLength) throw ApiException.badRequest(tooLong);
            out.add(w);
        }
        if (out.size() > maxCount) throw ApiException.badRequest(tooMany);
        return new ArrayList<>(new LinkedHashSet<>(out));
    }
}
