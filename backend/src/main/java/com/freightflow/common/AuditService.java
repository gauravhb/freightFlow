package com.freightflow.common;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Append-only audit log of user actions and system actions. */
@Service
public class AuditService {
    private final JdbcClient db;
    private final AppClock clock;

    public AuditService(JdbcClient db, AppClock clock) {
        this.db = db;
        this.clock = clock;
    }

    public void log(long tenantId, String actor, String action, Long bookingId, String detail, String result) {
        db.sql("insert into audit_log(tenant_id, at, actor, action, booking_id, detail, result) values (?,?,?,?,?,?,?)")
                .params(tenantId, Db.ts(clock.instant()), actor, action, bookingId, detail == null ? "" : detail,
                        result == null ? "" : result)
                .update();
    }
}
