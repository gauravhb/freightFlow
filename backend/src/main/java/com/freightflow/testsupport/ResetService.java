package com.freightflow.testsupport;

import com.freightflow.tenancy.Bootstrap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Wipes all data and recreates the base tenants. Used only by tests and the e2e profile
 * ({@link TestController} is not loaded in production).
 */
@Service
public class ResetService {
    public static final String TEST_PASSWORD = "relink@123";

    private final JdbcClient db;
    private final Bootstrap bootstrap;

    public ResetService(JdbcClient db, Bootstrap bootstrap) {
        this.db = db;
        this.bootstrap = bootstrap;
    }

    @Transactional
    public void resetToBaseTenants() {
        db.sql("""
                truncate table exception_owner, booking_block, rr_upload, gsp_call, audit_log, number_sequence, exception_ack, location_snapshot, location_event,
                  lr_version, lr, ewb_extension_failure, ewb_extension, ewb_partb, ewb, booking, rake_event, rake,
                  otp_challenge, app_user, tenant_settings, tenant restart identity cascade""").update();
        bootstrap.ensureRelink();
        long relink = db.sql("select id from tenant where code = 'relink'").query(Long.class).single();
        // Ops staff user (placeholder until Relink supplies its users).
        bootstrap.createUser(relink, "rahul", "Rahul Patil", "OPS", "9820000003", "rahul@relinklogistics.in", TEST_PASSWORD);
        // A second tenant, used to prove tenant isolation.
        long acme = bootstrap.createTenant("acme", "Acme Rail Movers Pvt Ltd", "07AABCA1234F1Z5",
                "Okhla Phase II, New Delhi", "+91 11 4000 0000", "ops@acmerail.in", "ACM", "RRL");
        bootstrap.createUser(acme, "ravi", "Ravi Sharma", "ADMIN", "9820000002", "ravi@acmerail.in", TEST_PASSWORD);
    }
}
