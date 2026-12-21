package com.tomato.live.testkit;

import com.tomato.live.dispatch.DispatchTuning;
import com.tomato.live.dispatch.DispatchWorker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Base class for integration tests: the REAL app on a random port, real Postgres (tomato_test) and
 * real Redis (database 1). Every test class uses the SAME configuration, so Spring starts the app once.
 * Each test starts from empty tables and an empty Redis database.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.database-url=${TEST_DATABASE_URL:postgresql://postgres@localhost:5432/tomato_test}",
        "spring.data.redis.url=${TEST_REDIS_URL:redis://localhost:6379/1}",
        "app.eval-enabled=true",
        "app.admin-password=test-admin-password",
        "app.dispatch.workers=8",
        "app.db-pool-size=24",
        "app.llm.timeout-ms=1500",
        "app.rate-limit.per-minute=100000",
        "app.rate-limit.public-per-minute-per-ip=100000",
        "app.rate-limit.auth-per-minute-per-ip=100000",
        "app.otp.dev-mode=true"
})
@Import(TestBeans.class)
public abstract class IntegrationTest {

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected StringRedisTemplate redis;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected FakeLlm fakeLlm;

    @Autowired
    protected DispatchTuning tuning;

    @Autowired
    protected DispatchWorker worker;

    protected Api api;

    @BeforeEach
    void resetState() {
        // Stop the background dispatch workers first: TRUNCATE takes table locks one by one, and a worker
        // still finishing a job from the previous test holds row locks across those tables -> deadlock.
        worker.stop();
        try {
            jdbc.sql("""
                    TRUNCATE otp_codes, dispatch_decisions, dispatch_jobs, payment_events, offers, order_events, orders,
                             menu_items, riders, restaurants, users CASCADE""").update();
            redis.execute(connection -> {
                connection.serverCommands().flushDb();
                return null;
            }, true);
        } finally {
            worker.start();
        }
        clock.reset();
        fakeLlm.reset();
        tuning.setOfferTtlSeconds(30);
        api = new Api("http://localhost:" + port, json);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
        tuning.setOfferTtlSeconds(30);
    }
}
