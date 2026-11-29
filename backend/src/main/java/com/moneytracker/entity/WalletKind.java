package com.moneytracker.entity;

/** Kind of wallet (계좌). */
public enum WalletKind implements CodedEnum {
    CASH("cash"),
    BANK("bank"),
    CARD("card"),
    INVEST("invest"),
    OTHER("other");

    private final String value;

    WalletKind(String value) {
        this.value = value;
    }

    @Override
    public String value() {
        return value;
    }

    /** The constant for a code, or null. */
    public static WalletKind parse(String value) {
        return CodedEnum.fromValue(WalletKind.class, value);
    }

    public static class JpaConverter extends CodedEnum.Converter<WalletKind> {
        public JpaConverter() {
            super(WalletKind.class);
        }
    }
}
