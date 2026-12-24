package cachelab.v1;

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
class PriceCacheRepositoryV1Test {

    static final long PRODUCT_ID = 1L;

    @Autowired
    JdbcTemplate jdbcTemplate;

    PriceCache serverA;
    PriceCache serverB;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM product_price");
        jdbcTemplate.update("INSERT INTO product_price (id, price) VALUES (?, ?)", PRODUCT_ID, 1000L);

        serverA = new PriceCacheRepositoryV1(jdbcTemplate);
        serverB = new PriceCacheRepositoryV1(jdbcTemplate);
    }

    // Com_select는 커넥션별 값 → 트랜잭션으로 묶어 같은 커넥션에서 센다
    @Test
    @Transactional
    @DisplayName("개선: 같은 상품을 3번 조회해도 쿼리가 나가지 않는다")
    void noQueryOnLookup() {
        long before = countSelectQueries();

        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(1000L);
        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(1000L);
        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(1000L);

        assertThat(countSelectQueries() - before).isZero();
    }

    @Test
    @DisplayName("문제: A에서 가격을 바꾸면 A는 새 가격, B는 옛 가격을 준다")
    void otherServerKeepsOldPrice() {
        serverA.changePrice(PRODUCT_ID, 2000L);

        assertThat(priceInDb()).isEqualTo(2000L);
        assertThat(serverA.getPrice(PRODUCT_ID)).isEqualTo(2000L);
        assertThat(serverB.getPrice(PRODUCT_ID)).isEqualTo(1000L);
    }

    @Test
    @DisplayName("없는 상품의 가격을 바꾸면 예외가 발생하고 캐시에도 남지 않는다")
    void changeUnknownProduct() {
        assertThatThrownBy(() -> serverA.changePrice(999L, 2000L))
                .isInstanceOf(EmptyResultDataAccessException.class);
        assertThatThrownBy(() -> serverA.getPrice(999L))
                .isInstanceOf(EmptyResultDataAccessException.class);
    }

    private long priceInDb() {
        return jdbcTemplate.queryForObject(
                "SELECT price FROM product_price WHERE id = ?", Long.class, PRODUCT_ID);
    }

    private long countSelectQueries() {
        return jdbcTemplate.queryForObject(
                "SHOW SESSION STATUS LIKE 'Com_select'",
                (rs, rowNum) -> rs.getLong("Value"));
    }
}
