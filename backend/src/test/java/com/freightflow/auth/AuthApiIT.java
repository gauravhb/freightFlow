package com.freightflow.auth;

import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/auth.md */
class AuthApiIT extends ApiIT {
    @Autowired LogSmsSender sms;

    @Test
    @DisplayName("AUTH-IT-01 / AUTH-001 correct password starts a session; wrong password does not")
    void passwordLogin() {
        Api a = anon();
        Api.Res bad = a.post("/api/v1/auth/login", Map.of("username", "neha", "password", "wrong"));
        assertThat(bad.status()).isEqualTo(401);
        assertThat(bad.code()).isEqualTo("BAD_CREDENTIALS");
        assertThat(a.get("/api/v1/me").status()).isEqualTo(401);

        Api.Res ok = a.post("/api/v1/auth/login", Map.of("username", "neha", "password", PW));
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.header("Set-Cookie")).contains("FFSESSION").contains("HttpOnly").contains("SameSite=Lax");
        Api.Res me = a.get("/api/v1/me");
        assertThat(me.at("/user/name").asText()).isEqualTo("Neha Kulkarni");
        assertThat(me.at("/user/role").asText()).isEqualTo("Relink Operations");
        assertThat(me.at("/tenant/gstin").asText()).isEqualTo("27AAPCR0094M1ZR");
    }

    @Test
    @DisplayName("AUTH-IT-02 / AUTH-002 OTP sign-in works once; the same code cannot be reused")
    void otpLogin() {
        Api a = anon();
        assertThat(a.post("/api/v1/auth/otp/send", Map.of("mobile", "98200 00001")).status()).isEqualTo(200);
        String code = sms.lastCode("9820000001").orElseThrow();
        assertThat(count("select count(*) from otp_challenge where mobile='9820000001' and code_hash <> ?", code)).isEqualTo(1);

        assertThat(a.post("/api/v1/auth/otp/verify", Map.of("mobile", "9820000001", "code", code)).status()).isEqualTo(200);
        assertThat(a.get("/api/v1/me").at("/user/name").asText()).isEqualTo("Neha Kulkarni");

        Api other = anon();
        assertThat(other.post("/api/v1/auth/otp/verify", Map.of("mobile", "9820000001", "code", code)).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("AUTH-IT-03 / AUTH-003 five wrong codes lock OTP for 15 minutes")
    void otpLockout() {
        Api a = anon();
        a.post("/api/v1/auth/otp/send", Map.of("mobile", "9820000001"));
        String code = sms.lastCode("9820000001").orElseThrow();
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++)
            assertThat(a.post("/api/v1/auth/otp/verify", Map.of("mobile", "9820000001", "code", wrong)).status()).isEqualTo(401);
        Api.Res locked = a.post("/api/v1/auth/otp/verify", Map.of("mobile", "9820000001", "code", code));
        assertThat(locked.status()).isEqualTo(429);
        assertThat(locked.code()).isEqualTo("OTP_LOCKED");

        clock.advance(Duration.ofMinutes(16));
        assertThat(a.post("/api/v1/auth/otp/send", Map.of("mobile", "9820000001")).status()).isEqualTo(200);
        String fresh = sms.lastCode("9820000001").orElseThrow();
        assertThat(a.post("/api/v1/auth/otp/verify", Map.of("mobile", "9820000001", "code", fresh)).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("AUTH-003 an OTP expires after 5 minutes and cannot be re-requested within 30 seconds")
    void otpExpiryAndThrottle() {
        Api a = anon();
        a.post("/api/v1/auth/otp/send", Map.of("mobile", "9820000001"));
        assertThat(a.post("/api/v1/auth/otp/send", Map.of("mobile", "9820000001")).code()).isEqualTo("OTP_TOO_SOON");
        String code = sms.lastCode("9820000001").orElseThrow();
        clock.advance(Duration.ofMinutes(6));
        assertThat(a.post("/api/v1/auth/otp/verify", Map.of("mobile", "9820000001", "code", code)).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("AUTH-IT-04 / AUTH-004 a switched-off sign-in method is rejected by the API")
    void methodSwitchedOff() {
        db.sql("update tenant_settings set login_password_enabled=false where tenant_id=(select id from tenant where code='relink')").update();
        Api.Res r = anon().post("/api/v1/auth/login", Map.of("username", "neha", "password", PW));
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.code()).isEqualTo("METHOD_DISABLED");
        // the other tenant is not affected
        assertThat(anon().post("/api/v1/auth/login", Map.of("username", "ravi", "password", PW)).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("AUTH-IT-06 / AUTH-008 after sign-out the same session gets 401")
    void logout() {
        Api a = neha();
        assertThat(a.get("/api/v1/me").status()).isEqualTo(200);
        assertThat(a.post("/api/v1/auth/logout", Map.of()).status()).isEqualTo(200);
        assertThat(a.get("/api/v1/me").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("AUTH-005 passwords are stored as bcrypt hashes")
    void passwordHashed() {
        String hash = db.sql("select password_hash from app_user where username='neha'").query(String.class).single();
        assertThat(hash).startsWith("$2").doesNotContain(PW);
    }

    @Test
    @DisplayName("AUTH-006 each session sees only its own tenant")
    void sessionTenant() {
        assertThat(ravi().get("/api/v1/me").at("/tenant/name").asText()).isEqualTo("Acme Rail Movers Pvt Ltd");
        assertThat(neha().get("/api/v1/me").at("/tenant/name").asText()).startsWith("Relink");
    }

    @Test
    @DisplayName("AUTH-009 password reset with an OTP")
    void passwordReset() {
        Api a = anon();
        a.post("/api/v1/auth/otp/send", Map.of("mobile", "9820000001"));
        String code = sms.lastCode("9820000001").orElseThrow();
        assertThat(a.post("/api/v1/auth/password/reset",
                Map.of("mobile", "9820000001", "code", code, "newPassword", "new-secret-1")).status()).isEqualTo(200);
        assertThat(anon().post("/api/v1/auth/login", Map.of("username", "neha", "password", PW)).status()).isEqualTo(401);
        anon().login("neha", "new-secret-1");
    }

    @Test
    @DisplayName("API writes must be JSON (CSRF protection)")
    void jsonOnly() throws Exception {
        var http = java.net.http.HttpClient.newHttpClient();
        var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/api/v1/auth/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("username=neha&password=x")).build();
        assertThat(http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(415);
    }
}
