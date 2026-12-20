package com.cinema.common.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;

/** Static accessors for the authenticated user (Keycloak JWT). */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Optional<Jwt> jwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken token) {
            return Optional.of(token.getToken());
        }
        return Optional.empty();
    }

    /** Keycloak user id ({@code sub}). Throws if not authenticated. */
    public static String id() {
        return jwt().map(Jwt::getSubject)
                .orElseThrow(() -> new IllegalStateException("No authenticated user"));
    }

    public static String email() {
        return jwt().map(j -> j.getClaimAsString("email")).orElse(null);
    }

    public static String username() {
        return jwt().map(j -> j.getClaimAsString("preferred_username")).orElse(null);
    }

    public static boolean hasRole(String role) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return false;
        }
        String authority = "ROLE_" + role;
        return auth.getAuthorities().stream().anyMatch(a -> authority.equals(a.getAuthority()));
    }

    public static boolean isStaffOrAdmin() {
        return hasRole("ADMIN") || hasRole("STAFF");
    }
}
