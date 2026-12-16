package com.freightflow.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * API writes must be JSON. Browsers cannot send cross-site JSON without a CORS preflight,
 * so together with the SameSite session cookie this blocks request forgery.
 */
public class JsonOnlyWritesFilter extends OncePerRequestFilter {
    private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (req.getRequestURI().startsWith("/api/") && WRITES.contains(req.getMethod())) {
            String ct = req.getContentType();
            if (ct == null || !ct.toLowerCase().startsWith("application/json")) {
                res.setStatus(415);
                res.setContentType("application/problem+json");
                res.getWriter().write("{\"status\":415,\"code\":\"JSON_REQUIRED\",\"detail\":\"Send application/json.\"}");
                return;
            }
        }
        chain.doFilter(req, res);
    }
}
