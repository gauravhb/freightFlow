package com.freightflow.common;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.Serializable;

/** The signed-in user and tenant for the current request. */
public final class Current {
    private Current() {}

    public record Principal(long userId, long tenantId, String username, String fullName, String role)
            implements Serializable {}

    public static Principal principal() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.getPrincipal() instanceof Principal p) return p;
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Please sign in.");
    }

    public static long tenantId() { return principal().tenantId(); }

    public static String actor() { return principal().fullName(); }
}
