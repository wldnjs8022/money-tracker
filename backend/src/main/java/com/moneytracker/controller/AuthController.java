package com.moneytracker.controller;

import com.moneytracker.dto.AuthDtos.AuthResponse;
import com.moneytracker.dto.AuthDtos.GuestRequest;
import com.moneytracker.dto.AuthDtos.LoginRequest;
import com.moneytracker.dto.AuthDtos.SignupRequest;
import com.moneytracker.dto.AuthDtos.UserView;
import com.moneytracker.security.AuthUser;
import com.moneytracker.security.JwtService;
import com.moneytracker.security.SessionCookie;
import com.moneytracker.service.AuthService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;
    private final JwtService jwt;
    private final SessionCookie cookies;

    public AuthController(AuthService auth, JwtService jwt, SessionCookie cookies) {
        this.auth = auth;
        this.jwt = jwt;
        this.cookies = cookies;
    }

    @GetMapping("/me")
    public UserView me(@AuthenticationPrincipal AuthUser user) {
        return UserView.of(auth.me(user));
    }

    @PostMapping("/guest")
    public AuthResponse guest(@RequestBody GuestRequest body, HttpServletResponse response) {
        return signIn(auth.guest(body.guestId()), response);
    }

    @PostMapping("/signup")
    public AuthResponse signup(
        @RequestBody SignupRequest body, @AuthenticationPrincipal AuthUser user, HttpServletResponse response) {
        return signIn(auth.signup(body, user), response);
    }

    @PostMapping("/login")
    public AuthResponse login(
        @RequestBody LoginRequest body, @AuthenticationPrincipal AuthUser user, HttpServletResponse response) {
        return signIn(auth.login(body, user), response);
    }

    /** Ends the session on every device (each earlier token stops working) and clears the cookie. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthUser user, HttpServletResponse response) {
        cookies.clear(response); // first, so this browser is signed out even if the version bump fails
        if (user != null) auth.logout(user);
        return ResponseEntity.noContent().build();
    }

    private AuthResponse signIn(AuthService.Result result, HttpServletResponse response) {
        cookies.write(response, jwt.issue(result.user()));
        return new AuthResponse(UserView.of(result.user()), result.merged());
    }
}
