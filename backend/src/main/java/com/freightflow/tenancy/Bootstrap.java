package com.freightflow.tenancy;

import com.freightflow.common.FfProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Creates tenant one (Relink) and its operations user on an empty database. */
@Component
public class Bootstrap {
    private static final Logger log = LoggerFactory.getLogger(Bootstrap.class);
    public static final String DEFAULT_TERMS = "Goods are carried at owner's risk unless insured. Subject to Mumbai "
            + "jurisdiction. Claims must be notified within 7 days of delivery.";

    private final JdbcClient db;
    private final PasswordEncoder encoder;
    private final FfProperties props;

    public Bootstrap(JdbcClient db, PasswordEncoder encoder, FfProperties props) {
        this.db = db;
        this.encoder = encoder;
        this.props = props;
    }

    @Transactional
    @Order(1)
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void ensureRelink() {
        Long existing = db.sql("select id from tenant where code='relink'").query(Long.class).optional().orElse(null);
        if (existing != null) return;
        long t = createTenant("relink", "Relink Logistics and Multimodal Pvt Ltd", "27AAPCR0094M1ZR",
                "Office 12, Sector 19D, Vashi, Navi Mumbai, MH 400703", "+91 22 4000 1200", "ops@relinklogistics.in",
                "RLM", "MMB");
        createUser(t, "neha", "Neha Kulkarni", "ADMIN", "9820000001", "neha@relinklogistics.in", props.bootstrapPassword());
        log.info("Created tenant 'relink' with admin user 'neha'.");
    }

    public long createTenant(String code, String name, String gstin, String address, String phone, String email,
                             String lrPrefix, String serviceLine) {
        long t = db.sql("""
                insert into tenant(code, name, gstin, address, phone, email, lr_prefix, service_line)
                values (?,?,?,?,?,?,?,?) returning id""")
                .params(code, name, gstin, address, phone, email, lrPrefix, serviceLine).query(Long.class).single();
        db.sql("insert into tenant_settings(tenant_id, lr_terms, alert_emails) values (?,?,?)")
                .params(t, DEFAULT_TERMS, "controltower@relinklogistics.in").update();
        return t;
    }

    /** AUTH-007: role OPS (Ops staff) or ADMIN. */
    public void createUser(long tenantId, String username, String fullName, String role, String mobile, String email,
                           String password) {
        db.sql("insert into app_user(tenant_id, username, full_name, role, mobile, email, password_hash) values (?,?,?,?,?,?,?)")
                .params(tenantId, username, fullName, role, mobile, email, encoder.encode(password)).update();
    }
}
