package com.freightflow.tenancy;

import com.freightflow.common.ApiException;
import com.freightflow.common.AuditService;
import com.freightflow.common.Current;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Tenants and their settings (spec: docs/specs/settings.md). */
@Service
public class TenantService {
    private final JdbcClient db;
    private final SecretCipher cipher;
    private final AuditService audit;

    public TenantService(JdbcClient db, SecretCipher cipher, AuditService audit) {
        this.db = db;
        this.cipher = cipher;
        this.audit = audit;
    }

    public record Tenant(long id, String code, String name, String gstin, String address, String phone, String email,
                         String lrPrefix, String serviceLine) {}

    public record Settings(String lrTerms, int freeTimeHours, long groundRentPerDayPaise, String digestTime,
                           String alertEmails, boolean loginPasswordEnabled, boolean loginOtpEnabled,
                           String gspProvider, String gspMode, boolean gspCredentialsSupplied,
                           boolean autoExtendDefault) {}

    public Tenant tenant(long id) {
        return db.sql("select * from tenant where id = ?").param(id)
                .query((rs, n) -> new Tenant(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                        rs.getString("gstin"), rs.getString("address"), rs.getString("phone"), rs.getString("email"),
                        rs.getString("lr_prefix"), rs.getString("service_line")))
                .optional().orElseThrow(() -> ApiException.notFound("Tenant"));
    }

    public Settings settings(long tenantId) {
        return db.sql("select * from tenant_settings where tenant_id = ?").param(tenantId)
                .query((rs, n) -> new Settings(rs.getString("lr_terms"), rs.getInt("free_time_hours"),
                        rs.getLong("ground_rent_per_day_paise"), rs.getString("digest_time"),
                        rs.getString("alert_emails"), rs.getBoolean("login_password_enabled"),
                        rs.getBoolean("login_otp_enabled"), rs.getString("gsp_provider"), rs.getString("gsp_mode"),
                        rs.getString("gsp_credentials_enc") != null, rs.getBoolean("auto_extend_default")))
                .optional().orElseThrow(() -> ApiException.notFound("Settings"));
    }

    public record SettingsUpdate(String lrTerms, int freeTimeHours, long groundRentPerDayRupees, String digestTime,
                                 String alertEmails, boolean loginPasswordEnabled, boolean loginOtpEnabled,
                                 boolean autoExtendDefault) {}

    /** SET-002..SET-007. */
    @Transactional
    public Settings update(SettingsUpdate u) {
        long t = Current.tenantId();
        if (!u.loginPasswordEnabled() && !u.loginOtpEnabled())
            throw ApiException.invalid("SIGN_IN_REQUIRED", "At least one sign-in method must stay on.");
        if (u.freeTimeHours() < 1 || u.freeTimeHours() > 720)
            throw ApiException.invalid("FREE_TIME_RANGE", "Free time must be between 1 and 720 hours.");
        if (u.groundRentPerDayRupees() < 0)
            throw ApiException.invalid("GROUND_RENT_RANGE", "Ground rent cannot be negative.");
        String terms = u.lrTerms() == null ? "" : u.lrTerms().trim();
        if (terms.length() > 2000) throw ApiException.invalid("TERMS_TOO_LONG", "Terms can be at most 2,000 characters.");
        if (u.digestTime() == null || !u.digestTime().matches("([01]\\d|2[0-3]):[0-5]\\d"))
            throw ApiException.invalid("DIGEST_TIME", "Digest time must be HH:MM.");

        Settings before = settings(t);
        db.sql("""
                update tenant_settings set lr_terms=?, free_time_hours=?, ground_rent_per_day_paise=?, digest_time=?,
                  alert_emails=?, login_password_enabled=?, login_otp_enabled=?, auto_extend_default=?
                where tenant_id=?""")
                .params(terms, u.freeTimeHours(), u.groundRentPerDayRupees() * 100, u.digestTime(),
                        u.alertEmails() == null ? "" : u.alertEmails().trim(), u.loginPasswordEnabled(),
                        u.loginOtpEnabled(), u.autoExtendDefault(), t)
                .update();
        Settings after = settings(t);
        audit.log(t, Current.actor(), "Settings saved", null, changed(before, after), "Saved");
        return after;
    }

    /** SET-005: credentials are write-only and stored encrypted. */
    @Transactional
    public void setGspCredentials(String username, String password) {
        long t = Current.tenantId();
        if (username == null || username.isBlank() || password == null || password.isBlank())
            throw ApiException.invalid("CREDENTIALS_REQUIRED", "Username and password are required.");
        db.sql("update tenant_settings set gsp_credentials_enc=? where tenant_id=?")
                .params(cipher.encrypt(username + "\n" + password), t).update();
        audit.log(t, Current.actor(), "GSP credentials updated", null, "credentials replaced", "Saved");
    }

    private static String changed(Settings a, Settings b) {
        List<String> c = new ArrayList<>();
        if (!Objects.equals(a.lrTerms(), b.lrTerms())) c.add("lrTerms");
        if (a.freeTimeHours() != b.freeTimeHours()) c.add("freeTimeHours " + a.freeTimeHours() + "→" + b.freeTimeHours());
        if (a.groundRentPerDayPaise() != b.groundRentPerDayPaise()) c.add("groundRentPerDay");
        if (!Objects.equals(a.digestTime(), b.digestTime())) c.add("digestTime");
        if (!Objects.equals(a.alertEmails(), b.alertEmails())) c.add("alertEmails");
        if (a.loginPasswordEnabled() != b.loginPasswordEnabled()) c.add("loginPasswordEnabled");
        if (a.loginOtpEnabled() != b.loginOtpEnabled()) c.add("loginOtpEnabled");
        if (a.autoExtendDefault() != b.autoExtendDefault()) c.add("autoExtendDefault");
        return c.isEmpty() ? "no changes" : String.join(", ", c);
    }
}
