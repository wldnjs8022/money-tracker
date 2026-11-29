package com.moneytracker.entity;

/** Why a record waits in the review queue (확인할 것). */
public enum ReviewReason implements CodedEnum {
    AI("ai"),
    NEW_PLACE("new_place"),
    UNCATEGORIZED("uncategorized");

    private final String value;

    ReviewReason(String value) {
        this.value = value;
    }

    @Override
    public String value() {
        return value;
    }

    /** The constant for a code, or null. */
    public static ReviewReason parse(String value) {
        return CodedEnum.fromValue(ReviewReason.class, value);
    }

    public static class JpaConverter extends CodedEnum.Converter<ReviewReason> {
        public JpaConverter() {
            super(ReviewReason.class);
        }
    }
}
