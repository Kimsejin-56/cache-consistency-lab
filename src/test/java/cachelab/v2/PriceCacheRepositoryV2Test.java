package cachelab.v2;

import static org.assertj.core.api.Assertions.assertThat;

import cachelab.TestcontainersConfiguration;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PriceCacheRepositoryV2Test {

    static final long PRODUCT_ID = 1L;
    static final int PRODUCTS = 100;

    @Autowired
    JdbcTemplate jdbcTemplate;

    PriceCacheRepositoryV2 serverA;
    PriceCacheRepositoryV2 serverB;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM product_price");
        jdbcTemplate.update("INSERT INTO product_price (id, price) SELECT seq, 1000 FROM seq_1_to_" + PRODUCTS);

        serverA = new PriceCacheRepositoryV2(jdbcTemplate);
        serverB = new PriceCacheRepositoryV2(jdbcTemplate);
    }

    @Test
    @DisplayName("개선: A에서 가격을 바꾸면 B는 TTL이 끝난 뒤 새 가격을 준다")
    void otherServerSeesNewPriceAfterRefresh() {
        serverA.changePrice(PRODUCT_ID, 2000L);
        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(2000L);
        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(1000L);

        serverB.refresh();

        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(2000L);
    }

    // Rows_read는 커넥션별 값 → 트랜잭션으로 묶어 같은 커넥션에서 센다
    @Test
    @Transactional
    @DisplayName("문제: 바뀐 가격이 없어도 TTL이 끝날 때마다 전체 행을 읽는다")
    void readAllRowsEveryRefresh() {
        long before = countRowsRead();

        serverB.refresh();
        serverB.refresh();

        assertThat(countRowsRead() - before).isEqualTo(PRODUCTS * 2);
    }

    @Test
    @DisplayName("갱신하는 도중에 조회해도 기존 가격을 준다")
    void keepOldPriceWhileRefreshing() {
        AtomicLong priceWhileRefreshing = new AtomicLong();
        LoadingHookJdbcTemplate hooked = new LoadingHookJdbcTemplate(jdbcTemplate.getDataSource());
        PriceCacheRepositoryV2 server = new PriceCacheRepositoryV2(hooked);
        hooked.beforeLoad = () -> priceWhileRefreshing.set(server.getPrice(PRODUCT_ID));

        server.refresh();

        assertThat(priceWhileRefreshing).hasValue(1000L);
    }

    @Test
    @DisplayName("전체 갱신은 30초마다 실행되도록 등록된다")
    void refreshEvery30Seconds() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(SchedulingConfig.class);
            context.registerBean(PriceCacheRepositoryV2.class, () -> serverA);
            context.refresh();

            assertThat(context.getBean(ScheduledTaskHolder.class).getScheduledTasks())
                    .singleElement()
                    .extracting(task -> ((FixedDelayTask) task.getTask()).getIntervalDuration())
                    .isEqualTo(Duration.ofSeconds(30));
        }
    }

    private long countRowsRead() {
        return jdbcTemplate.queryForObject(
                "SHOW SESSION STATUS LIKE 'Rows_read'",
                (rs, rowNum) -> rs.getLong("Value"));
    }

    @EnableScheduling
    static class SchedulingConfig {
    }

    static class LoadingHookJdbcTemplate extends JdbcTemplate {

        Runnable beforeLoad = () -> {};

        LoadingHookJdbcTemplate(DataSource dataSource) {
            super(dataSource);
        }

        @Override
        public void query(String sql, RowCallbackHandler handler) {
            beforeLoad.run();
            super.query(sql, handler);
        }
    }
}
