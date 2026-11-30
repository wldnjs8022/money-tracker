package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.common.Ids;
import com.moneytracker.dto.WalletDtos.WalletInput;
import com.moneytracker.entity.Wallet;
import com.moneytracker.entity.WalletKind;
import com.moneytracker.repository.TransactionRepository;
import com.moneytracker.repository.WalletRepository;
import com.moneytracker.security.AuthUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletService {

    static final String NOT_FOUND = "계좌를 찾을 수 없어요.";

    private final WalletRepository wallets;
    private final TransactionRepository transactions;
    private final UserLock lock;

    public WalletService(WalletRepository wallets, TransactionRepository transactions, UserLock lock) {
        this.wallets = wallets;
        this.transactions = transactions;
        this.lock = lock;
    }

    record Valid(String name, WalletKind kind, long openingBalance, String color, boolean archived) {}

    /** A new wallet may leave the opening balance out (0); a full edit must name it, so null never resets it. */
    private static Valid validate(WalletInput in, boolean creating) {
        if (in == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        String name = Inputs.name(in.name(), 40);
        WalletKind kind = WalletKind.parse(in.kind());
        if (kind == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        if (in.openingBalance() == null && !creating) throw ApiException.badRequest("시작 잔액을 입력해 주세요.");
        long opening = in.openingBalance() == null ? 0 : in.openingBalance();
        if (opening < -Inputs.MAX_AMOUNT || opening > Inputs.MAX_AMOUNT) throw ApiException.badRequest("잔액이 너무 커요.");
        String color = Inputs.color(in.color(), "#64748b");
        boolean archived = in.archived() != null && in.archived();
        return new Valid(name, kind, opening, color, archived);
    }

    @Transactional
    public String create(AuthUser user, WalletInput in) {
        Valid v = validate(in, true);
        lock.acquire(user);
        int next = wallets.nextSortOrder(user.id());
        Wallet wallet = Wallet.create(user.id(), v.name(), v.kind(), v.openingBalance(), v.color(), next, v.archived());
        wallets.save(wallet);
        return wallet.getId();
    }

    @Transactional
    public void update(AuthUser user, String id, WalletInput in) {
        String walletId = Ids.normalize(id);
        if (walletId == null) throw ApiException.notFound(NOT_FOUND);
        Valid v = validate(in, false);
        lock.acquire(user);
        Wallet wallet = wallets.findByIdAndUserId(walletId, user.id()).orElseThrow(() -> ApiException.notFound(NOT_FOUND));
        wallet.update(v.name(), v.kind(), v.openingBalance(), v.color(), v.archived());
    }

    /** Only an unused wallet can go; one with records is archived instead, so no balance changes. */
    @Transactional
    public void delete(AuthUser user, String id) {
        String walletId = Ids.normalize(id);
        if (walletId == null) throw ApiException.notFound(NOT_FOUND);
        lock.acquire(user);
        long used = transactions.countForWallet(user.id(), walletId);
        if (used > 0) throw ApiException.conflict("거래가 " + used + "건 있는 계좌는 삭제할 수 없어요. 대신 보관해 주세요.");
        Wallet wallet = wallets.findByIdAndUserId(walletId, user.id()).orElseThrow(() -> ApiException.notFound(NOT_FOUND));
        wallets.delete(wallet);
    }
}
