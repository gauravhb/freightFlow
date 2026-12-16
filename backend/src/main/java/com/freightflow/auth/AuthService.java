package com.freightflow.auth;

import com.freightflow.common.ApiException;
import com.freightflow.common.AppClock;
import com.freightflow.common.Current;
import com.freightflow.common.Db;
import com.freightflow.tenancy.TenantService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** Password and OTP sign-in (spec: docs/specs/auth.md). */
@Service
public class AuthService {
    static final Duration OTP_TTL = Duration.ofMinutes(5);
    static final int OTP_MAX_ATTEMPTS = 5;
    static final Duration OTP_LOCK = Duration.ofMinutes(15);
    static final Duration OTP_RESEND_GAP = Duration.ofSeconds(30);
    static final int OTP_PER_HOUR = 5;

    private final JdbcClient db;
    private final PasswordEncoder encoder;
    private final TenantService tenants;
    private final SmsSender sms;
    private final AppClock clock;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public AuthService(JdbcClient db, PasswordEncoder encoder, TenantService tenants, SmsSender sms, AppClock clock) {
        this.db = db;
        this.encoder = encoder;
        this.tenants = tenants;
        this.sms = sms;
        this.clock = clock;
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    private record UserRow(long id, long tenantId, String username, String fullName, String role, String hash,
                           boolean active) {
        Current.Principal principal() { return new Current.Principal(id, tenantId, username, fullName, role); }
    }

    private Optional<UserRow> user(String where, Object value) {
        return db.sql("select * from app_user where " + where + " = ?").param(value)
                .query((rs, n) -> new UserRow(rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("username"),
                        rs.getString("full_name"), rs.getString("role"), rs.getString("password_hash"),
                        rs.getBoolean("active")))
                .optional();
    }

    private static ApiException badCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS", "Username or password is not correct.");
    }

    /** AUTH-001, AUTH-004. */
    public Current.Principal passwordLogin(String username, String password) {
        UserRow u = user("username", username == null ? "" : username.trim().toLowerCase()).orElse(null);
        if (u == null || !u.active() || password == null || !encoder.matches(password, u.hash())) {
            if (u == null) encoder.matches("x", dummyHash); // same timing for unknown users
            throw badCredentials();
        }
        if (!tenants.settings(u.tenantId()).loginPasswordEnabled())
            throw new ApiException(HttpStatus.FORBIDDEN, "METHOD_DISABLED", "Password sign-in is switched off.");
        return u.principal();
    }

    /** AUTH-002: sends an OTP if the mobile belongs to an active user. Always answers the same way. */
    @Transactional
    public void sendOtp(String mobile) {
        String m = normaliseMobile(mobile);
        Instant now = clock.instant();
        Instant locked = db.sql("select max(locked_until) as v from otp_challenge where mobile = ?").param(m)
                .query((rs, n) -> Optional.ofNullable(Db.instant(rs, "v"))).single().orElse(null);
        if (locked != null && locked.isAfter(now)) throw otpLocked();
        Instant last = db.sql("select max(created_at) as v from otp_challenge where mobile = ?").param(m)
                .query((rs, n) -> Optional.ofNullable(Db.instant(rs, "v"))).single().orElse(null);
        if (last != null && last.plus(OTP_RESEND_GAP).isAfter(now))
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_TOO_SOON", "Please wait 30 seconds before asking for another code.");
        int lastHour = db.sql("select count(*) from otp_challenge where mobile = ? and created_at > ?")
                .params(m, Db.ts(now.minus(Duration.ofHours(1)))).query(Integer.class).single();
        if (lastHour >= OTP_PER_HOUR)
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_HOURLY_LIMIT", "Too many codes requested. Try again later.");

        UserRow u = user("mobile", m).orElse(null);
        if (u == null || !u.active()) return;
        if (!tenants.settings(u.tenantId()).loginOtpEnabled())
            throw new ApiException(HttpStatus.FORBIDDEN, "METHOD_DISABLED", "Mobile OTP sign-in is switched off.");
        String code = String.format("%06d", random.nextInt(1_000_000));
        db.sql("insert into otp_challenge(mobile, code_hash, created_at, expires_at) values (?,?,?,?)")
                .params(m, encoder.encode(code), Db.ts(now), Db.ts(now.plus(OTP_TTL))).update();
        sms.send(m, code + " is your FreightFlow sign-in code. It is valid for 5 minutes.");
    }

    private static ApiException otpLocked() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_LOCKED",
                "Too many wrong codes. Try again in 15 minutes.");
    }

    private static ApiException badOtp() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "BAD_OTP", "The code is not correct or has expired.");
    }

    /** AUTH-002, AUTH-003. Checks the newest code; noRollbackFor keeps the attempt count. */
    @Transactional(noRollbackFor = ApiException.class)
    public Current.Principal verifyOtp(String mobile, String code) {
        String m = normaliseMobile(mobile);
        Instant now = clock.instant();
        record Ch(long id, String hash, Instant expires, int attempts, Instant lockedUntil, Instant used) {}
        Ch ch = db.sql("select * from otp_challenge where mobile = ? order by created_at desc, id desc limit 1 for update")
                .param(m)
                .query((rs, n) -> new Ch(rs.getLong("id"), rs.getString("code_hash"), Db.instant(rs, "expires_at"),
                        rs.getInt("attempts"), Db.instant(rs, "locked_until"), Db.instant(rs, "used_at")))
                .optional().orElseThrow(AuthService::badOtp);
        if (ch.lockedUntil() != null && ch.lockedUntil().isAfter(now)) throw otpLocked();
        if (ch.used() != null || ch.expires().isBefore(now)) throw badOtp();
        if (code == null || !encoder.matches(code.trim(), ch.hash())) {
            int attempts = ch.attempts() + 1;
            db.sql("update otp_challenge set attempts = ?, locked_until = ? where id = ?")
                    .params(attempts, attempts >= OTP_MAX_ATTEMPTS ? Db.ts(now.plus(OTP_LOCK)) : null, ch.id()).update();
            throw badOtp();
        }
        db.sql("update otp_challenge set used_at = ? where id = ?").params(Db.ts(now), ch.id()).update();
        UserRow u = user("mobile", m).filter(UserRow::active).orElseThrow(AuthService::badOtp);
        if (!tenants.settings(u.tenantId()).loginOtpEnabled())
            throw new ApiException(HttpStatus.FORBIDDEN, "METHOD_DISABLED", "Mobile OTP sign-in is switched off.");
        return u.principal();
    }

    /** AUTH-009: reset the password with a code sent to the registered mobile. */
    @Transactional(noRollbackFor = ApiException.class)
    public void resetPassword(String mobile, String code, String newPassword) {
        if (newPassword == null || newPassword.length() < 8)
            throw ApiException.invalid("WEAK_PASSWORD", "Use at least 8 characters.");
        Current.Principal p = verifyOtp(mobile, code);
        db.sql("update app_user set password_hash = ? where id = ?").params(encoder.encode(newPassword), p.userId()).update();
    }

    static String normaliseMobile(String mobile) {
        String d = mobile == null ? "" : mobile.replaceAll("\\D", "");
        if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        if (!d.matches("[6-9]\\d{9}")) throw ApiException.invalid("BAD_MOBILE", "Enter a 10-digit mobile number.");
        return d;
    }
}
