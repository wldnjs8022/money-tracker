package com.moneytracker.entity;

/** A category is for income or for expenses, never both. */
public enum CategoryKind implements CodedEnum {
    INCOME("income"),
    EXPENSE("expense");

    private final String value;

    CategoryKind(String value) {
        this.value = value;
    }

    @Override
    public String value() {
        return value;
    }

    /** The constant for a code, or null. */
    public static CategoryKind parse(String value) {
        return CodedEnum.fromValue(CategoryKind.class, value);
    }

    public static class JpaConverter extends CodedEnum.Converter<CategoryKind> {
        public JpaConverter() {
            super(CategoryKind.class);
        }
    }
}
