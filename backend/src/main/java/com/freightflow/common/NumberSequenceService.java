package com.freightflow.common;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gap-free running numbers per tenant, series and period. The upsert takes a row lock, so
 * concurrent callers get distinct consecutive values; a rolled-back caller releases its value.
 */
@Service
public class NumberSequenceService {
    private final JdbcClient db;

    public NumberSequenceService(JdbcClient db) { this.db = db; }

    @Transactional(propagation = Propagation.MANDATORY)
    public long next(long tenantId, String series, String period) {
        return db.sql("""
                insert into number_sequence(tenant_id, series, period, last_value) values (?,?,?,1)
                on conflict (tenant_id, series, period) do update set last_value = number_sequence.last_value + 1
                returning last_value""")
                .params(tenantId, series, period)
                .query(Long.class).single();
    }

    /** Make the next value at least {@code start + 1} (used to continue an existing paper series). */
    @Transactional
    public void ensureAtLeast(long tenantId, String series, String period, long start) {
        db.sql("""
                insert into number_sequence(tenant_id, series, period, last_value) values (?,?,?,?)
                on conflict (tenant_id, series, period) do update
                  set last_value = greatest(number_sequence.last_value, excluded.last_value)""")
                .params(tenantId, series, period, start).update();
    }
}
