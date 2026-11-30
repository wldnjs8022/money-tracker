package com.moneytracker.dto;

public final class WalletDtos {

    private WalletDtos() {}

    /** A wallet with its computed balance and how many records touch it. */
    public record WalletView(
        String id,
        String name,
        String kind,
        String color,
        long openingBalance,
        boolean archived,
        int sortOrder,
        long balance,
        long txnCount) {}

    public record WalletInput(String name, String kind, Long openingBalance, String color, Boolean archived) {}
}
