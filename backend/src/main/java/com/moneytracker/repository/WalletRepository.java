package com.moneytracker.repository;

import com.moneytracker.entity.Wallet;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WalletRepository extends JpaRepository<Wallet, String> {

    Optional<Wallet> findByIdAndUserId(String id, String userId);

    List<Wallet> findByUserIdOrderBySortOrderAscCreatedAtAsc(String userId);

    long countByUserIdAndIdIn(String userId, Collection<String> ids);

    @Query("select coalesce(max(w.sortOrder), -1) + 1 from Wallet w where w.userId = :userId")
    int nextSortOrder(@Param("userId") String userId);
}
