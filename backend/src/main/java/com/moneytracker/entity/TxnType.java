package com.moneytracker.entity;

/** Income adds to its wallet, an expense takes from it, a transfer moves money between two wallets. */
public enum TxnType implements CodedEnum {
    INCOME("income"),
    EXPENSE("expense"),
    TRANSFER("transfer");

    private final String value;

    TxnType(String value) {
        this.value = value;
    }

    @Override
    public String value() {
        return value;
    }

    /** The constant for a code, or null. */
    public static TxnType parse(String value) {
        return CodedEnum.fromValue(TxnType.class, value);
    }

    public static class JpaConverter extends CodedEnum.Converter<TxnType> {
        public JpaConverter() {
            super(TxnType.class);
        }
    }
}
