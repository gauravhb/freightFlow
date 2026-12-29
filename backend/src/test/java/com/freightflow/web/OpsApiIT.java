package com.freightflow.web;

import com.freightflow.common.Ist;
import com.freightflow.rail.RailService;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Charges retired, control tower, public tracking and settings (docs/specs/charges.md, control-tower.md, public-tracking.md, settings.md). */
class OpsApiIT extends ApiIT {
    @Autowired RailService rail;

    @Test
    @DisplayName("CHG retired (decision 22): no charges endpoints and no ground-rent settings")
    void chargesRetired() {
        Api a = neha();
        long id = book(a);
        assertThat(a.get("/api/v1/bookings/" + id + "/charges").status()).isEqualTo(404);
        assertThat(a.put("/api/v1/bookings/" + id + "/charges", Map.of("firstMile", 1)).status()).isIn(404, 405);
        var s = a.get("/api/v1/settings").body().path("settings");
        assertThat(s.has("groundRentPerDayPaise")).isFalse();
        assertThat(s.has("digestTime")).isFalse();
        assertThat(a.get("/api/v1/bookings/" + id).body().at("/booking/freightRailPaise").asLong()).isEqualTo(2380000);
    }

    @Test
    @DisplayName("TWR-IT-01 / TWR-002..TWR-006 control tower numbers match the lists they open")
    void controlTower() {
        Api a = neha();
        book(a);
        long t = bookAtTerminal(a);
        bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(49));
        var s = a.get("/api/v1/control-tower/summary").body();
        assertThat(s.path("inTransit").asInt()).isEqualTo(3);
        var excList = a.get("/api/v1/exceptions").body();
        assertThat(s.path("needAttention").asInt()).isEqualTo(excList.size()).isPositive();
        assertThat(s.at("/byStage/road1").asInt()).isEqualTo(1);
        assertThat(s.at("/byStage/terminal").asInt()).isEqualTo(1);
        long upcomingIn24 = 0;
        var now = clock.instant();
        for (var u : a.get("/api/v1/extensions/upcoming").body()) {
            var exp = java.time.Instant.parse(u.path("expiresAt").asText());
            if (exp.isAfter(now) && !exp.isAfter(now.plus(Duration.ofHours(24)))) upcomingIn24++;
        }
        assertThat(s.path("expiring24h").asLong()).isEqualTo(upcomingIn24);
        assertThat(s.at("/topExceptions/0/key").asText()).isEqualTo(excList.get(0).path("key").asText());
        assertThat(excList.findValuesAsText("bookingId")).contains(String.valueOf(t));
    }

    @Test
    @DisplayName("TRK-IT-01 / TRK-002, TRK-003 the public page shows status but no prices, GSTINs or contacts")
    void publicTracking() {
        Api a = neha();
        long id = bookOnRail(a, "282000012", "26121130851");
        clock.advance(Duration.ofHours(17));
        rail.pollRunning();
        String token = db.sql("select tracking_token from booking where id=?").param(id).query(String.class).single();
        Api.Res r = anon().get("/api/v1/public/track/" + token);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.at("/headline").asText()).isEqualTo("On the train");
        assertThat(r.at("/lastSeen").asText()).startsWith("Last seen at ");
        assertThat(r.at("/lrNo").asText()).isEqualTo("RLM/26-27/MMB/000001");
        assertThat(r.at("/steps/2/state").asText()).isEqualTo("current");
        String json = r.body().toString();
        assertThat(json).doesNotContainPattern("\\d{2}[A-Z]{5}\\d{4}[A-Z]\\d[A-Z][0-9A-Z]") // GSTIN
                .doesNotContain("₹").doesNotContain("9876543210").doesNotContain("Ramesh").doesNotContain("26121130851")
                .doesNotContain("282000012").doesNotContain("HR 55 AB 1234");
    }

    @Test
    @DisplayName("TRK-IT-02 / TRK-007, TRK-008 unknown token is 404; too many requests are 429")
    void trackingLimits() {
        Api x = anon();
        assertThat(x.get("/api/v1/public/track/abcdefghijklmnopqrstuvwx").status()).isEqualTo(404);
        assertThat(x.get("/api/v1/public/track/abcdefghijklmnopqrstuvwx").body().path("detail").asText()).isEqualTo("Tracking link not found.");
        int last = 0;
        for (int i = 0; i < 100; i++) last = x.get("/api/v1/public/track/abcdefghijklmnopqrstuvwx").status();
        assertThat(last).isEqualTo(429);
    }

    @Test
    @DisplayName("SET-IT-01 / SET-003 lowering free time raises Over free time for a container already past it")
    void freeTime() {
        Api a = neha();
        bookAtTerminal(a);
        clock.advance(Duration.ofHours(30));
        assertThat(a.get("/api/v1/exceptions").body().size()).isZero();
        expectOk(a.put("/api/v1/settings", settings(24, true, true)));
        assertThat(a.get("/api/v1/exceptions").body().get(0).path("detail").asText()).isEqualTo("30h at DLIB · free time 24h");
    }

    @Test
    @DisplayName("SET-IT-02 / SET-004 both sign-in methods cannot be off; SET-IT-03 settings never return credentials")
    void signInRules() {
        Api a = neha();
        assertThat(a.put("/api/v1/settings", settings(48, false, false)).code()).isEqualTo("SIGN_IN_REQUIRED");
        var s = a.get("/api/v1/settings").body();
        assertThat(s.at("/settings/gspCredentialsSupplied").asBoolean()).isFalse();
        assertThat(s.toString()).doesNotContain("gspCredentialsEnc");
        assertThat(s.at("/tenant/gstin").asText()).isEqualTo("27AAPCR0094M1ZR");
        assertThat(count("select count(*) from audit_log where action='Settings saved'")).isZero();
        expectOk(a.put("/api/v1/settings", settings(48, true, false)));
        assertThat(count("select count(*) from audit_log where action='Settings saved' and detail like '%loginOtpEnabled%'")).isEqualTo(1);
    }

    @Test
    @DisplayName("SET-008 new terms apply to new LR versions only")
    void terms() {
        Api a = neha();
        long id = bookArrived(a, "282000012", "26121130851");
        var body = settings(48, true, true);
        body.put("lrTerms", "New terms 2027.");
        expectOk(a.put("/api/v1/settings", body));
        expectOk(a.post("/api/v1/bookings/" + id + "/last-mile",
                Map.of("vehicle", "RJ20GA4411", "driver", "Vinod Meena", "driverMobile", "9811122233")));
        var v = a.get("/api/v1/bookings/" + id + "/lr").body().path("versions");
        assertThat(v.get(0).at("/content/terms").asText()).startsWith("Goods are carried");
        assertThat(v.get(1).at("/content/terms").asText()).isEqualTo("New terms 2027.");
    }

    private static java.util.Map<String, Object> settings(int free, boolean pw, boolean otp) {
        var m = new java.util.LinkedHashMap<String, Object>();
        m.put("lrTerms", "Goods are carried at owner's risk unless insured. Subject to Mumbai jurisdiction. Claims must be notified within 7 days of delivery.");
        m.put("freeTimeHours", free);
        m.put("alertEmails", "controltower@relinklogistics.in");
        m.put("loginPasswordEnabled", pw);
        m.put("loginOtpEnabled", otp);
        m.put("autoExtendDefault", true);
        return m;
    }

    @Test
    @DisplayName("Unknown routes need sign-in; the SPA routes are served without it")
    void security() {
        assertThat(anon().get("/api/v1/bookings").status()).isEqualTo(401);
        assertThat(anon().get("/api/v1/control-tower/summary").status()).isEqualTo(401);
        assertThat(Ist.date(clock.instant())).isEqualTo(LocalDate.of(2026, 12, 16));
    }
}
