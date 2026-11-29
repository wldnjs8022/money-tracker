package com.moneytracker.entity;

import com.moneytracker.common.Ids;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * A member (email + password) or a guest. A guest has neither: its browser keeps a random UUID
 * in localStorage and the server keeps only that UUID's SHA-256, which is how the guest is found.
 */
@Entity
@Table(name = "users")
public class User extends BaseEntity {

    @Column(length = 255)
    private String email;

    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 50)
    private String name = "";

    @Column(nullable = false)
    private boolean guest;

    @Column(name = "guest_key_hash", length = 64)
    private String guestKeyHash;

    /** Signed into every session token. Bumping it ends every token issued before. */
    @Column(name = "session_version", nullable = false)
    private int sessionVersion;

    protected User() {}

    private User(String id) {
        super(id);
    }

    public static User member(String email, String passwordHash, String name) {
        User user = new User(Ids.newId());
        user.email = email;
        user.passwordHash = passwordHash;
        user.name = name;
        user.guest = false;
        return user;
    }

    public static User guest(String guestKeyHash) {
        User user = new User(Ids.newId());
        user.guest = true;
        user.guestKeyHash = guestKeyHash;
        return user;
    }

    /**
     * Sign-up from a guest session: the same row (and all its data) becomes the account. Tokens
     * issued to the guest stop working, so only the browser that signed up holds the new account.
     */
    public void promote(String email, String passwordHash, String name) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.name = name;
        this.guest = false;
        this.guestKeyHash = null;
        endSessions();
    }

    /** Signs out everywhere: every token issued so far stops working. */
    public void endSessions() {
        sessionVersion++;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getName() {
        return name;
    }

    public boolean isGuest() {
        return guest;
    }

    public int getSessionVersion() {
        return sessionVersion;
    }
}
