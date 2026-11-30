package com.moneytracker.security;

/** The signed-in user of a request (a member or a guest), as the session cookie names it. */
public record AuthUser(String id, boolean guest) {}
