package com.moneytracker.dto;

import com.moneytracker.entity.User;

/** Shapes for /api/auth. Mirrors CurrentUser and AuthResponse in frontend/src/api/types.ts. */
public final class AuthDtos {

    private AuthDtos() {}

    public record UserView(String id, String name, String email, boolean guest) {
        public static UserView of(User user) {
            return new UserView(user.getId(), user.getName(), user.getEmail(), user.isGuest());
        }
    }

    /** `merged`: guest records carried into this account by the request. */
    public record AuthResponse(UserView user, long merged) {}

    public record GuestRequest(String guestId) {}

    public record SignupRequest(String name, String email, String password, String guestId) {}

    public record LoginRequest(String email, String password, String guestId) {}
}
