package cachelab.v3;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cachelab.TestcontainersConfiguration;
import java.time.Duration;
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
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PriceCacheRepositoryV3Test {

    static final long PRODUCT_ID = 1L;
    static final int PRODUCTS = 100;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;

    PriceCacheRepositoryV3 serverA;
    PriceCacheRepositoryV3 serverB;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM product_price");
        jdbcTemplate.update("INSERT INTO product_price (id, price) SELECT seq, 1000 FROM seq_1_to_" + PRODUCTS);
        jdbcTemplate.update("REPLACE INTO cache_version (id, version) VALUES (1, 0)");

        serverA = new PriceCacheRepositoryV3(jdbcTemplate, transactionTemplate);
        serverB = new PriceCacheRepositoryV3(jdbcTemplate, transactionTemplate);
    }

    // Rows_read는 커넥션별 값 → 트랜잭션으로 묶어 같은 커넥션에서 센다
    @Test
    @Transactional
    @DisplayName("개선: 바뀐 가격이 없으면 확인할 때마다 버전 1행만 읽는다")
    void readOnlyVersionWhenNothingChanged() {
        long before = countRowsRead();

        serverB.refreshIfChanged();
        serverB.refreshIfChanged();

        assertThat(countRowsRead() - before).isEqualTo(2);
    }

    @Test
    @DisplayName("A에서 가격을 바꾸면 A는 바로, B는 다음 확인 때 새 가격을 준다")
    void otherServerSeesNewPriceAfterCheck() {
        serverA.changePrice(PRODUCT_ID, 2000L);
        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(2000L);
        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(1000L);

        serverB.refreshIfChanged();

        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(2000L);
    }

    @Test
    @DisplayName("B가 갱신하는 도중에 A가 가격을 바꿔도 B는 다음 확인 때 새 가격을 준다")
    void changeWhileRefreshingIsNotMissed() {
        LoadingHookJdbcTemplate hooked = new LoadingHookJdbcTemplate(jdbcTemplate.getDataSource());
        PriceCacheRepositoryV3 hookedB = new PriceCacheRepositoryV3(hooked, transactionTemplate);
        serverA.changePrice(PRODUCT_ID, 1500L);
        hooked.afterLoad = () -> serverA.changePrice(PRODUCT_ID, 2000L);

        hookedB.refreshIfChanged();
        assertThat(hookedB.getPrice(PRODUCT_ID)).isEqualTo(1500L);

        hooked.afterLoad = () -> {};
        hookedB.refreshIfChanged();
        assertThat(hookedB.getPrice(PRODUCT_ID)).isEqualTo(2000L);
    }

    @Test
    @DisplayName("버전을 올리지 못하면 가격 변경도 취소된다")
    void priceAndVersionChangeTogether() {
        jdbcTemplate.update("DELETE FROM cache_version");

        assertThatThrownBy(() -> serverA.changePrice(PRODUCT_ID, 2000L))
                .isInstanceOf(IllegalStateException.class);

        assertThat(priceInDb()).isEqualTo(1000L);
    }

    @Test
    @DisplayName("문제: 버전을 올리지 않고 DB를 직접 수정하면 확인해도 계속 옛 가격을 준다")
    void directDbUpdateIsNeverDetected() {
        jdbcTemplate.update("UPDATE product_price SET price = 2000 WHERE id = ?", PRODUCT_ID);

        serverB.refreshIfChanged();
        serverB.refreshIfChanged();

        assertThat(priceInDb()).isEqualTo(2000L);
        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(1000L);
    }

    @Test
    @DisplayName("버전 확인은 30초마다 실행되도록 등록된다")
    void checkEvery30Seconds() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(SchedulingConfig.class);
            context.registerBean(PriceCacheRepositoryV3.class, () -> serverA);
            context.refresh();

            assertThat(context.getBean(ScheduledTaskHolder.class).getScheduledTasks())
                    .singleElement()
                    .extracting(task -> ((FixedDelayTask) task.getTask()).getIntervalDuration())
                    .isEqualTo(Duration.ofSeconds(30));
        }
    }

    private long priceInDb() {
        return jdbcTemplate.queryForObject(
                "SELECT price FROM product_price WHERE id = ?", Long.class, PRODUCT_ID);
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

        Runnable afterLoad = () -> {};

        LoadingHookJdbcTemplate(DataSource dataSource) {
            super(dataSource);
        }

        @Override
        public void query(String sql, RowCallbackHandler handler) {
            super.query(sql, handler);
            afterLoad.run();
        }
    }
}
