package com.moneytracker.entity;

import com.moneytracker.common.Ids;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * A place money sits: cash, a bank account, a credit card, an investment account.
 * The balance is never stored: it is the opening balance plus the wallet's transactions
 * (see LedgerQueryRepository). A card's balance goes negative as it is spent.
 */
@Entity
@Table(name = "wallets")
public class Wallet extends BaseEntity {

    @Column(name = "user_id", nullable = false, length = 36)
    private String userId;

    @Column(nullable = false, length = 40)
    private String name;

    @Convert(converter = WalletKind.JpaConverter.class)
    @Column(nullable = false, length = 10)
    private WalletKind kind;

    @Column(name = "opening_balance", nullable = false)
    private long openingBalance;

    @Column(nullable = false, length = 7)
    private String color;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean archived;

    protected Wallet() {}

    private Wallet(String id) {
        super(id);
    }

    public static Wallet create(
        String userId, String name, WalletKind kind, long openingBalance, String color, int sortOrder, boolean archived) {
        Wallet w = new Wallet(Ids.newId());
        w.userId = userId;
        w.name = name;
        w.kind = kind;
        w.openingBalance = openingBalance;
        w.color = color;
        w.sortOrder = sortOrder;
        w.archived = archived;
        return w;
    }

    public void update(String name, WalletKind kind, long openingBalance, String color, boolean archived) {
        this.name = name;
        this.kind = kind;
        this.openingBalance = openingBalance;
        this.color = color;
        this.archived = archived;
    }

    /** Guest merge: the wallet now belongs to the account, after the account's own wallets. */
    public void moveTo(String userId, int sortOrder, String name) {
        this.userId = userId;
        this.sortOrder = sortOrder;
        this.name = name;
    }

    public String getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public WalletKind getKind() {
        return kind;
    }

    public long getOpeningBalance() {
        return openingBalance;
    }

    public String getColor() {
        return color;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isArchived() {
        return archived;
    }
}
