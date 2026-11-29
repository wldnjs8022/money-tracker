package com.moneytracker.entity;

/** Where a new record came from: the full form, the rule-parsed quick entry line, or an AI draft. */
public enum EntryOrigin implements CodedEnum {
    FORM("form"),
    QUICK("quick"),
    AI("ai");

    private final String value;

    EntryOrigin(String value) {
        this.value = value;
    }

    @Override
    public String value() {
        return value;
    }

    /** The constant for a code, or null. */
    public static EntryOrigin parse(String value) {
        return CodedEnum.fromValue(EntryOrigin.class, value);
    }

    public static class JpaConverter extends CodedEnum.Converter<EntryOrigin> {
        public JpaConverter() {
            super(EntryOrigin.class);
        }
    }
}
