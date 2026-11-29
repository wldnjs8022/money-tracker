package com.moneytracker.common;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public final class Ids {

    private static final Pattern UUID_TEXT =
        Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private Ids() {}

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    public static boolean isUuid(String value) {
        return value != null && UUID_TEXT.matcher(value).matches();
    }

    /** A UUID in canonical lowercase, or null when it isn't one. */
    public static String normalize(String value) {
        return isUuid(value) ? value.toLowerCase(Locale.ROOT) : null;
    }
}
