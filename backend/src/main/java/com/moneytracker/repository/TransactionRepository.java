package com.moneytracker.repository;

import com.moneytracker.entity.Transaction;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository extends JpaRepository<Transaction, String> {

    Optional<Transaction> findByIdAndUserId(String id, String userId);

    /** Whether any of the user's records already names this place (the 새 곳 check). */
    boolean existsByUserIdAndPlaceKey(String userId, String placeKey);

    long countByUserId(String userId);

    @Query("select count(t) from Transaction t where t.userId = :userId and (t.walletId = :walletId or t.toWalletId = :walletId)")
    long countForWallet(@Param("userId") String userId, @Param("walletId") String walletId);

    /** Marks a pending record reviewed. Returns 0 when it isn't the user's or isn't pending. */
    @Modifying
    @Query("""
        update Transaction t set t.reviewedAt = :now, t.updatedAt = :now
        where t.id = :id and t.userId = :userId and t.reviewReason is not null and t.reviewedAt is null""")
    int confirmIfPending(@Param("id") String id, @Param("userId") String userId, @Param("now") Instant now);

    // Guest merge: the guest's records onto the account's wallets and categories, then to the account.
    // Nothing else about a record changes, its updatedAt included.

    @Modifying
    @Query("update Transaction t set t.categoryId = :to where t.userId = :userId and t.categoryId = :from")
    void moveToCategory(@Param("userId") String userId, @Param("from") String from, @Param("to") String to);

    @Modifying
    @Query("update Transaction t set t.walletId = :to where t.userId = :userId and t.walletId = :from")
    void moveToWallet(@Param("userId") String userId, @Param("from") String from, @Param("to") String to);

    /** The receiving side of a transfer. */
    @Modifying
    @Query("update Transaction t set t.toWalletId = :to where t.userId = :userId and t.toWalletId = :from")
    void moveToTargetWallet(@Param("userId") String userId, @Param("from") String from, @Param("to") String to);

    @Modifying
    @Query("update Transaction t set t.userId = :to where t.userId = :from")
    int moveToUser(@Param("from") String from, @Param("to") String to);

    /** Removes every record of a user (tags go with them by the foreign key). */
    @Modifying
    @Query("delete from Transaction t where t.userId = :userId")
    int deleteAllForUser(@Param("userId") String userId);
}
