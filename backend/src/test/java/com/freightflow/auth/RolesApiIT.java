package com.freightflow.auth;

import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/auth.md AUTH-007, AUTH-012; settings.md SET-009. */
class RolesApiIT extends ApiIT {

    @Test
    @DisplayName("AUTH-IT-07 / AUTH-012, SET-IT-04 Ops staff get 403 on settings but use bookings; Admin gets settings")
    void opsStaffAndAdmin() {
        Api ops = rahul();
        var me = ops.get("/api/v1/me").body();
        assertThat(me.at("/user/role").asText()).isEqualTo("Ops staff");
        assertThat(me.at("/user/admin").asBoolean()).isFalse();
        Api.Res get = ops.get("/api/v1/settings");
        assertThat(get.status()).isEqualTo(403);
        assertThat(get.code()).isEqualTo("ADMIN_ONLY");
        assertThat(ops.put("/api/v1/settings", Map.of("freeTimeHours", 24)).status()).isEqualTo(403);
        assertThat(ops.put("/api/v1/settings/gsp-credentials", Map.of("username", "u", "password", "p")).status()).isEqualTo(403);
        long id = book(ops);
        assertThat(ops.get("/api/v1/bookings/" + id).status()).isEqualTo(200);
        assertThat(ops.get("/api/v1/exceptions").status()).isEqualTo(200);

        Api admin = neha();
        assertThat(admin.get("/api/v1/me").body().at("/user/role").asText()).isEqualTo("Admin");
        assertThat(admin.get("/api/v1/settings").status()).isEqualTo(200);
        assertThat(count("select count(*) from app_user where role not in ('OPS','ADMIN')")).isZero();
    }

    @Test
    @DisplayName("AUTH-007 a role outside OPS/ADMIN cannot be stored")
    void roleConstraint() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> db.sql("update app_user set role = 'FINANCE' where username = 'rahul'").update())
                .hasMessageContaining("app_user_role");
    }
}
