package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.common.Ids;
import com.moneytracker.common.Texts;
import com.moneytracker.dto.AuthDtos.LoginRequest;
import com.moneytracker.dto.AuthDtos.SignupRequest;
import com.moneytracker.entity.User;
import com.moneytracker.repository.TransactionRepository;
import com.moneytracker.repository.UserRepository;
import com.moneytracker.security.AuthUser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sign-up, login and guest sessions. A guest is a real user row without email or password, so
 * everything else works the same for it. Signing up from a guest keeps its data in place; logging
 * into an existing account merges the guest's data into it (GuestMergeService).
 */
@Service
public class AuthService {

    static final String BAD_LOGIN = "이메일 또는 비밀번호가 맞지 않아요.";
    /**
     * The browser's own rule for type="email" (ASCII only), checked after lowercasing, plus a dot in
     * the domain. v2 refused non-ASCII addresses too.
     */
    private static final Pattern EMAIL = Pattern.compile(
        "[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");
    private static final int MAX_EMAIL = 255;
    private static final int MIN_PASSWORD = 8;
    /** BCrypt reads at most 72 bytes. */
    private static final int MAX_PASSWORD_BYTES = 72;

    public record Result(User user, long merged) {}

    private final UserRepository users;
    private final TransactionRepository transactions;
    private final DefaultData defaults;
    private final GuestMergeService merger;
    private final PasswordEncoder passwords;
    /** Compared against when the email is unknown, so a miss takes as long as a wrong password. */
    private final String dummyHash;

    public AuthService(
        UserRepository users, TransactionRepository transactions, DefaultData defaults, GuestMergeService merger,
        PasswordEncoder passwords) {
        this.users = users;
        this.transactions = transactions;
        this.defaults = defaults;
        this.merger = merger;
        this.passwords = passwords;
        this.dummyHash = passwords.encode("not-a-real-password");
    }

    @Transactional(readOnly = true)
    public User me(AuthUser auth) {
        return users.findById(auth.id()).orElseThrow(() -> ApiException.unauthorized("로그인이 필요해요."));
    }

    /** The guest for this browser's UUID, created (with the default wallets and categories) on first use. */
    @Transactional
    public Result guest(String guestId) {
        String key = guestKey(guestId);
        if (key == null) throw ApiException.badRequest("게스트 정보가 올바르지 않아요. 새로고침해 주세요.");
        User user = users.findByGuestKeyHash(key).orElseGet(() -> {
            User guest = users.save(User.guest(key));
            defaults.seedFor(guest.getId());
            return guest;
        });
        return new Result(user, 0);
    }

    /**
     * READ COMMITTED (login too): the password check runs first and takes a while, and what comes after
     * it has to see what was saved meanwhile. A row that isn't there then locks no gap either.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result signup(SignupRequest req, AuthUser current) {
        if (req == null) throw ApiException.badRequest("입력값을 확인해 주세요.");
        String email = email(req.email());
        String password = req.password() == null ? "" : req.password();
        checkPassword(password);
        String name = Texts.cut(Texts.trim(req.name()), 50);
        if (name.isEmpty()) name = "나";
        if (users.existsByEmail(email)) throw ApiException.conflict("이미 가입된 이메일이에요.");
        String hash = passwords.encode(password);

        User guest = lockGuestOf(current, req.guestId());
        if (guest != null) {
            guest.promote(email, hash, name);
            return new Result(guest, transactions.countByUserId(guest.getId()));
        }
        User user = users.save(User.member(email, hash, name));
        defaults.seedFor(user.getId());
        return new Result(user, 0);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result login(LoginRequest req, AuthUser current) {
        if (req == null) throw ApiException.unauthorized(BAD_LOGIN);
        String email = Texts.trim(req.email()).toLowerCase(Locale.ROOT);
        String password = req.password() == null ? "" : req.password();
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) throw ApiException.unauthorized(BAD_LOGIN);
        User user = email.isEmpty() || email.length() > MAX_EMAIL ? null : users.findByEmail(email).orElse(null);
        if (user == null || user.isGuest()) {
            passwords.matches(password, dummyHash);
            throw ApiException.unauthorized(BAD_LOGIN);
        }
        if (!passwords.matches(password, user.getPasswordHash())) throw ApiException.unauthorized(BAD_LOGIN);

        User guest = lockGuestOf(current, req.guestId());
        return new Result(user, guest == null ? 0 : merger.merge(guest, user));
    }

    /** Sign-out: every token issued to this user so far stops working, on every device. */
    @Transactional
    public void logout(AuthUser auth) {
        users.lockById(auth.id()).ifPresent(User::endSessions);
    }

    /**
     * The guest whose data should come along: the signed-in guest, else the one the browser's UUID names.
     * It stays locked until the transaction ends, so a save from another tab lands before (and comes
     * along) or waits to see what became of the guest. One that stopped being a guest while we waited
     * doesn't count.
     */
    private User lockGuestOf(AuthUser current, String guestId) {
        if (current != null && current.guest()) {
            User signedIn = users.lockGuestById(current.id()).orElse(null);
            if (signedIn != null) return signedIn;
        }
        String key = guestKey(guestId);
        return key == null ? null : users.findIdByGuestKeyHash(key).flatMap(users::lockGuestById).orElse(null);
    }

    private static String email(String raw) {
        String email = Texts.trim(raw).toLowerCase(Locale.ROOT);
        if (email.length() > MAX_EMAIL || !EMAIL.matcher(email).matches()) throw ApiException.badRequest("이메일 형식이 올바르지 않아요.");
        return email;
    }

    private static void checkPassword(String password) {
        if (password.length() < MIN_PASSWORD) throw ApiException.badRequest("비밀번호는 " + MIN_PASSWORD + "자 이상이어야 해요.");
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw ApiException.badRequest("비밀번호가 너무 길어요. 영문 기준 72자까지 쓸 수 있어요.");
        }
    }

    /** SHA-256 of the canonical UUID: the server never stores the guest's key itself. */
    static String guestKey(String guestId) {
        String id = Ids.normalize(guestId);
        if (id == null) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
