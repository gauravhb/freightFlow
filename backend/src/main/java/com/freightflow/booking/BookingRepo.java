package com.freightflow.booking;

import com.freightflow.common.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Reads bookings. Every tenant-facing read filters by tenant_id. */
@Repository
public class BookingRepo {
    private final JdbcClient db;

    public BookingRepo(JdbcClient db) { this.db = db; }

    /** A booking of this tenant, or 404 (never reveals another tenant's booking). */
    public Booking get(long tenantId, long id) {
        return db.sql("select * from booking where tenant_id = ? and id = ?").params(tenantId, id)
                .query(Booking::map).optional().orElseThrow(() -> ApiException.notFound("Booking"));
    }

    /** Same, with a row lock for state changes. */
    public Booking lock(long tenantId, long id) {
        return db.sql("select * from booking where tenant_id = ? and id = ? for update").params(tenantId, id)
                .query(Booking::map).optional().orElseThrow(() -> ApiException.notFound("Booking"));
    }

    /** Any tenant's booking by id: only for public pages that already resolved a token. */
    public Optional<Booking> byId(long id) {
        return db.sql("select * from booking where id = ?").param(id).query(Booking::map).optional();
    }

    public Optional<Booking> byToken(String token) {
        return db.sql("select * from booking where tracking_token = ?").param(token).query(Booking::map).optional();
    }

    /** Open bookings of every tenant (for jobs). */
    public List<Booking> openAll() {
        return db.sql("select * from booking where stage <> 'delivered' order by id").query(Booking::map).list();
    }

    public List<Booking> open(long tenantId) {
        return db.sql("select * from booking where tenant_id = ? and stage <> 'delivered' order by id")
                .param(tenantId).query(Booking::map).list();
    }

    public List<Booking> onRake(long rakeId) {
        return db.sql("select * from booking where rake_id = ? order by id").param(rakeId).query(Booking::map).list();
    }

    /** Every booking (all tenants) that existed on or after the given time and is not delivered before it. */
    public List<Booking> activeSince(java.time.Instant since) {
        return db.sql("select * from booking where delivered_at is null or delivered_at >= ? order by id")
                .param(java.sql.Timestamp.from(since)).query(Booking::map).list();
    }
}
