package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.repository.UserRepository;
import com.moneytracker.security.AuthUser;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * One user's writes run one at a time: every write takes the user's row lock before it reads anything.
 * InnoDB takes a transaction's snapshot at its first plain read, so what a write reads is what the one
 * before it left. Edits of different fields of one record both land, a tag or keyword list never mixes
 * two requests, and nothing is saved to a guest while a login moves its data away.
 */
@Component
public class UserLock {

    private final UserRepository users;

    public UserLock(UserRepository users) {
        this.users = users;
    }

    /** Call this first in a write's transaction. The user may be gone by now: a guest merged in another tab. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(AuthUser user) {
        if (users.lockById(user.id()).isEmpty()) throw ApiException.unauthorized("로그인이 필요해요.");
    }
}
