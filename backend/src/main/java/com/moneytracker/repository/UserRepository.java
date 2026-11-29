package com.moneytracker.repository;

import com.moneytracker.entity.User;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, String> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGuestKeyHash(String guestKeyHash);

    boolean existsByEmail(String email);

    /** SELECT ... FOR UPDATE: held until the transaction ends (UserLock). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> lockById(@Param("id") String id);

    /** The same, for a row that is still a guest once the lock is held. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id and u.guest = true")
    Optional<User> lockGuestById(@Param("id") String id);

    /**
     * Only the id, to lock the row by it: locking through the key's own index takes that entry first,
     * the other way round from a merge or a promotion, and the two deadlock.
     */
    @Query("select u.id from User u where u.guestKeyHash = :hash")
    Optional<String> findIdByGuestKeyHash(@Param("hash") String hash);
}
