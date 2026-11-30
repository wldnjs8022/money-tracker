package com.moneytracker.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.util.UrlPathHelper;

/** Which requests are API calls, judged on the decoded path the way Spring MVC routes them. */
final class ApiPaths {

    private ApiPaths() {}

    /** The decoded path within the app: `/%61pi/auth/me` is `/api/auth/me`. */
    static String path(HttpServletRequest request) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(request);
    }

    /** The same paths Spring Security's `/api/**` covers, `/api` itself included. */
    static boolean isApi(HttpServletRequest request) {
        String path = path(request);
        return path.equals("/api") || path.startsWith("/api/");
    }
}
