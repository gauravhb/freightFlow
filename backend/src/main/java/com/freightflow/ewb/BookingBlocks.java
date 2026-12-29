package com.freightflow.ewb;

import com.freightflow.common.AppClock;
import com.freightflow.common.Db;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * BKG-002 / EXC-008: records booking attempts blocked because the tenant is not the EWB's transporter. Written in its
 * own transaction so the record survives the rejected booking.
 */
@Component
public class BookingBlocks {
    private final JdbcClient db;
    private final AppClock clock;

    public BookingBlocks(JdbcClient db, AppClock clock) {
        this.db = db;
        this.clock = clock;
    }

    public record Block(long id, String ewbNo, String consignorName, String transporterGstin, String transporterName,
                        int attempts, Instant firstAt, Instant lastAt, String lastBy) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(long tenantId, GspClient.EwbInfo info, String actor) {
        Instant now = clock.instant();
        db.sql("""
                insert into booking_block(tenant_id, ewb_no, consignor_name, transporter_gstin, transporter_name,
                  first_at, last_at, last_by) values (?,?,?,?,?,?,?,?)
                on conflict (tenant_id, ewb_no) do update set attempts = booking_block.attempts + 1,
                  last_at = excluded.last_at, last_by = excluded.last_by,
                  transporter_gstin = excluded.transporter_gstin, transporter_name = excluded.transporter_name""")
                .params(tenantId, info.ewbNo(), info.consignor().name(), info.transporterGstin(), info.transporterName(),
                        Db.ts(now), Db.ts(now), actor).update();
    }

    /** Blocked EWBs of a tenant that still have no booking. */
    public List<Block> open(long tenantId) {
        return db.sql("""
                select k.* from booking_block k where k.tenant_id = ?
                  and not exists (select 1 from booking b where b.tenant_id = k.tenant_id and b.ewb_no = k.ewb_no)
                order by k.first_at""")
                .param(tenantId)
                .query((rs, n) -> new Block(rs.getLong("id"), rs.getString("ewb_no"), rs.getString("consignor_name"),
                        rs.getString("transporter_gstin"), rs.getString("transporter_name"), rs.getInt("attempts"),
                        Db.instant(rs, "first_at"), Db.instant(rs, "last_at"), rs.getString("last_by")))
                .list();
    }
}
