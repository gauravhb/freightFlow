package com.freightflow.auth;

import com.freightflow.common.AppClock;
import com.freightflow.common.Current;
import com.freightflow.tenancy.TenantService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
public class AuthController {
    private final AuthService auth;
    private final TenantService tenants;
    private final SecurityContextRepository repo;
    private final AppClock clock;

    public AuthController(AuthService auth, TenantService tenants, SecurityContextRepository repo, AppClock clock) {
        this.clock = clock;
        this.auth = auth;
        this.tenants = tenants;
        this.repo = repo;
    }

    public record LoginRequest(String username, String password) {}
    public record OtpSend(String mobile) {}
    public record OtpVerify(String mobile, String code) {}
    public record Reset(String mobile, String code, String newPassword) {}

    @PostMapping("/api/v1/auth/login")
    public Map<String, Object> login(@RequestBody LoginRequest r, HttpServletRequest req, HttpServletResponse res) {
        return startSession(auth.passwordLogin(r.username(), r.password()), req, res);
    }

    @PostMapping("/api/v1/auth/otp/send")
    public Map<String, Object> sendOtp(@RequestBody OtpSend r) {
        auth.sendOtp(r.mobile());
        return Map.of("sent", true);
    }

    @PostMapping("/api/v1/auth/otp/verify")
    public Map<String, Object> verifyOtp(@RequestBody OtpVerify r, HttpServletRequest req, HttpServletResponse res) {
        return startSession(auth.verifyOtp(r.mobile(), r.code()), req, res);
    }

    @PostMapping("/api/v1/auth/password/reset")
    public Map<String, Object> reset(@RequestBody Reset r) {
        auth.resetPassword(r.mobile(), r.code(), r.newPassword());
        return Map.of("reset", true);
    }

    /** AUTH-008. */
    @PostMapping("/api/v1/auth/logout")
    public Map<String, Object> logout(HttpServletRequest req) {
        HttpSession s = req.getSession(false);
        if (s != null) s.invalidate();
        SecurityContextHolder.clearContext();
        return Map.of("signedOut", true);
    }

    /** AUTH-010: who is signed in, and for which tenant. */
    @GetMapping("/api/v1/me")
    public Map<String, Object> me() {
        Current.Principal p = Current.principal();
        TenantService.Tenant t = tenants.tenant(p.tenantId());
        return Map.of("user", Map.of("name", p.fullName(), "username", p.username(), "role", roleLabel(p.role()),
                        "roleCode", p.role(), "admin", "ADMIN".equals(p.role())),
                "tenant", Map.of("name", t.name(), "gstin", t.gstin(), "code", t.code()),
                "now", clock.instant());
    }

    /** AUTH-007: Ops staff or Admin. */
    static String roleLabel(String role) { return "ADMIN".equals(role) ? "Admin" : "Ops staff"; }

    private Map<String, Object> startSession(Current.Principal p, HttpServletRequest req, HttpServletResponse res) {
        HttpSession old = req.getSession(false);
        if (old != null) old.invalidate(); // new session id on every sign-in
        req.getSession(true);
        var token = new UsernamePasswordAuthenticationToken(p, null, List.of(new SimpleGrantedAuthority("ROLE_" + p.role())));
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(token);
        SecurityContextHolder.setContext(ctx);
        repo.saveContext(ctx, req, res);
        SecurityContextHolder.setContext(ctx);
        return me();
    }
}
