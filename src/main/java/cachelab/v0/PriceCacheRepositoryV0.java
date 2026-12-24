package cachelab.v0;

import cachelab.common.PriceCache;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

public class PriceCacheRepositoryV0 implements PriceCache {

    private final JdbcTemplate jdbcTemplate;

    public PriceCacheRepositoryV0(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public long getPrice(long productId) {
        return jdbcTemplate.queryForObject(
                "SELECT price FROM product_price WHERE id = ?", Long.class, productId);
    }

    @Override
    public void changePrice(long productId, long newPrice) {
        int updated = jdbcTemplate.update(
                "UPDATE product_price SET price = ? WHERE id = ?", newPrice, productId);
        if (updated == 0) {
            throw new EmptyResultDataAccessException("상품이 없습니다. id=" + productId, 1);
        }
    }
}
