package com.moneytracker.service;

import com.moneytracker.common.Texts;
import com.moneytracker.entity.Category;
import com.moneytracker.entity.User;
import com.moneytracker.entity.Wallet;
import com.moneytracker.repository.CategoryRepository;
import com.moneytracker.repository.TransactionRepository;
import com.moneytracker.repository.UserRepository;
import com.moneytracker.repository.WalletRepository;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Logging into an existing account from a guest session: the guest's data joins the account, then
 * the guest row goes. Every record comes along, and no record or opening balance is edited; a guest
 * wallet that maps onto the account's is taken to be the same wallet, so its opening balance (0 or
 * the same) isn't counted twice:
 *
 * - A guest category with the same kind and name (ignoring case) as one of the account's maps onto
 *   it and adds its keywords, except words the account owns, up to 50. Others move over without the
 *   keywords the account owns.
 * - A guest wallet maps onto an active account wallet of the same kind and name when its opening
 *   balance is 0 or the same, at most one guest wallet per account wallet. Every other one moves
 *   over, renamed "이름 (게스트)" when any account wallet (archived too) or a moved one has the name.
 * - Every record moves over with its review state, source line and creation time.
 * The rules are spelled out in docs/api.md.
 */
@Service
public class GuestMergeService {

    private final UserRepository users;
    private final WalletRepository wallets;
    private final CategoryRepository categories;
    private final TransactionRepository transactions;
    private final EntityManager entities;

    public GuestMergeService(
        UserRepository users, WalletRepository wallets, CategoryRepository categories, TransactionRepository transactions,
        EntityManager entities) {
        this.users = users;
        this.wallets = wallets;
        this.categories = categories;
        this.transactions = transactions;
        this.entities = entities;
    }

    /** Returns how many records moved. Runs inside the login's transaction, which already locked the guest. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long merge(User guest, User account) {
        String guestId = guest.getId();
        String accountId = account.getId();
        // The account's own writes wait too (always the guest first, so no deadlock). Then read it again: a
        // sign-out elsewhere may have ended its sessions since the password check.
        users.lockById(accountId);
        entities.refresh(account);
        Map<String, String> categoryMap = mergeCategories(guestId, accountId);
        Map<String, String> walletMap = mergeWallets(guestId, accountId);

        // A few statements however many records there are, so the two locks are held briefly. The owner
        // last: the others find the guest's records by it.
        categoryMap.forEach((from, to) -> {
            if (!from.equals(to)) transactions.moveToCategory(guestId, from, to);
        });
        walletMap.forEach((from, to) -> {
            if (from.equals(to)) return;
            transactions.moveToWallet(guestId, from, to);
            transactions.moveToTargetWallet(guestId, from, to);
        });
        long moved = transactions.moveToUser(guestId, accountId);
        // Moves first, then the guest: deleting it cascades to the wallets and categories it still owns.
        transactions.flush();
        users.delete(guest);
        return moved;
    }

    private static String key(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    private Map<String, String> mergeCategories(String guestId, String accountId) {
        List<Category> accountCategories = categories.findByUserIdOrderBySortOrderAscCreatedAtAsc(accountId);
        Map<String, Category> keywordOwner = new HashMap<>();
        for (Category c : accountCategories) c.getKeywords().forEach(k -> keywordOwner.put(Texts.wordKey(k), c));

        Map<String, String> map = new HashMap<>();
        int next = categories.nextSortOrder(accountId);
        for (Category g : categories.findByUserIdOrderBySortOrderAscCreatedAtAsc(guestId)) {
            Category match = accountCategories.stream()
                .filter(c -> c.getKind() == g.getKind() && key(c.getName()).equals(key(g.getName())))
                .findFirst().orElse(null);
            if (match != null) {
                for (String k : g.getKeywords()) {
                    if (keywordOwner.containsKey(Texts.wordKey(k))
                        || match.getKeywords().size() >= CategoryService.MAX_KEYWORDS) continue;
                    match.addKeyword(k);
                    keywordOwner.put(Texts.wordKey(k), match);
                }
                map.put(g.getId(), match.getId());
            } else {
                List<String> kept = g.getKeywords().stream()
                    .filter(k -> !keywordOwner.containsKey(Texts.wordKey(k))).toList();
                g.update(g.getName(), g.getIcon(), g.getColor(), kept);
                g.moveTo(accountId, next++);
                kept.forEach(k -> keywordOwner.put(Texts.wordKey(k), g));
                map.put(g.getId(), g.getId());
            }
        }
        return map;
    }

    private Map<String, String> mergeWallets(String guestId, String accountId) {
        List<Wallet> accountWallets = wallets.findByUserIdOrderBySortOrderAscCreatedAtAsc(accountId);
        Set<String> takenNames = new HashSet<>();
        accountWallets.forEach(w -> takenNames.add(key(w.getName())));
        // Two guest wallets never land on one account wallet: a transfer between them would vanish.
        Set<String> usedTargets = new HashSet<>();

        Map<String, String> map = new HashMap<>();
        int next = wallets.nextSortOrder(accountId);
        for (Wallet g : wallets.findByUserIdOrderBySortOrderAscCreatedAtAsc(guestId)) {
            Wallet match = accountWallets.stream()
                .filter(w -> !w.isArchived() && w.getKind() == g.getKind() && key(w.getName()).equals(key(g.getName())))
                .findFirst().orElse(null);
            boolean sameBalance = match != null
                && (g.getOpeningBalance() == 0 || g.getOpeningBalance() == match.getOpeningBalance());
            if (sameBalance && usedTargets.add(match.getId())) {
                map.put(g.getId(), match.getId());
                continue;
            }
            String name = takenNames.contains(key(g.getName())) ? renamed(g.getName(), takenNames) : g.getName();
            g.moveTo(accountId, next++, name);
            takenNames.add(key(name));
            map.put(g.getId(), g.getId());
        }
        return map;
    }

    private static String renamed(String name, Set<String> taken) {
        for (int i = 1; ; i++) {
            String suffix = i == 1 ? " (게스트)" : " (게스트 " + i + ")";
            String candidate = Texts.cut(name, 40 - suffix.length()) + suffix;
            if (!taken.contains(key(candidate))) return candidate;
        }
    }
}
