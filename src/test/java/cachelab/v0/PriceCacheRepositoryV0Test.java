package cachelab.v0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cachelab.TestcontainersConfiguration;
import cachelab.common.PriceCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PriceCacheRepositoryV0Test {

    static final long PRODUCT_ID = 1L;

    @Autowired
    JdbcTemplate jdbcTemplate;

    PriceCache serverA;
    PriceCache serverB;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM product_price");
        jdbcTemplate.update("INSERT INTO product_price (id, price) VALUES (?, ?)", PRODUCT_ID, 1000L);

        serverA = new PriceCacheRepositoryV0(jdbcTemplate);
        serverB = new PriceCacheRepositoryV0(jdbcTemplate);
    }

    @Test
    @DisplayName("DB에 저장된 가격을 조회한다")
    void getPrice() {
        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(1000L);
    }

    // Com_select는 커넥션별 값 → 트랜잭션으로 묶어 같은 커넥션에서 센다
    @Test
    @Transactional
    @DisplayName("문제: 같은 상품을 3번 조회하면 쿼리도 3번 나간다")
    void queryEveryTime() {
        long before = countSelectQueries();

        serverA.getPrice(PRODUCT_ID);
        serverA.getPrice(PRODUCT_ID);
        serverA.getPrice(PRODUCT_ID);

        assertThat(countSelectQueries() - before).isEqualTo(3);
    }

    @Test
    @DisplayName("A에서 가격을 바꾸면 B도 바로 새 가격을 조회한다")
    void otherServerSeesNewPrice() {
        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(1000L);

        serverA.changePrice(PRODUCT_ID, 2000L);

        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(2000L);
        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(2000L);
    }

    @Test
    @DisplayName("없는 상품의 가격을 바꾸면 예외가 발생한다")
    void changeUnknownProduct() {
        assertThatThrownBy(() -> serverA.changePrice(999L, 2000L))
                .isInstanceOf(EmptyResultDataAccessException.class);
    }

    private long countSelectQueries() {
        return jdbcTemplate.queryForObject(
                "SHOW SESSION STATUS LIKE 'Com_select'",
                (rs, rowNum) -> rs.getLong("Value"));
    }
}
