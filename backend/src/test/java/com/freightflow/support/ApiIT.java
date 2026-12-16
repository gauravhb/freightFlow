package com.freightflow.support;

import com.freightflow.common.AppClock;
import com.freightflow.common.Ist;
import com.freightflow.testsupport.ResetService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Base for API integration tests: the real app on a random port, a real PostgreSQL
 * (Testcontainers), a clean database and a fixed clock before every test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
public abstract class ApiIT {
    /** 16 Dec 2026, 17:40 IST: the prototype's demo "now". */
    public static final Instant T0 = Ist.at(LocalDate.of(2026, 12, 16), 17, 40);
    public static final String PW = ResetService.TEST_PASSWORD;

    @LocalServerPort protected int port;
    @Autowired protected JdbcClient db;
    @Autowired protected AppClock clock;
    @Autowired protected ResetService reset;

    @BeforeEach
    void cleanState() {
        reset.resetToBaseTenants();
        clock.setFixed(T0);
        afterReset();
    }

    /** Hook for subclasses (e.g. resetting mocks). */
    protected void afterReset() {}

    protected Api anon() { return new Api(port); }

    protected Api neha() { return new Api(port).login("neha", PW); }

    /** User of the second tenant ("acme"), for isolation tests. */
    protected Api ravi() { return new Api(port).login("ravi", PW); }

    protected int count(String sql, Object... params) {
        return db.sql(sql).params(params).query(Integer.class).single();
    }
}
