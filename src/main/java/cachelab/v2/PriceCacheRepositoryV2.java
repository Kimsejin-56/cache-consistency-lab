package cachelab.v2;

import cachelab.common.PriceCache;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

public class PriceCacheRepositoryV2 implements PriceCache {

    private static final long TTL_SECONDS = 30;

    private final JdbcTemplate jdbcTemplate;
    private volatile Map<Long, Long> prices;

    public PriceCacheRepositoryV2(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.prices = loadAll();
    }

    @Override
    public long getPrice(long productId) {
        Long price = prices.get(productId);
        if (price == null) {
            throw new EmptyResultDataAccessException("상품이 없습니다. id=" + productId, 1);
        }
        return price;
    }

    @Override
    public void changePrice(long productId, long newPrice) {
        int updated = jdbcTemplate.update(
                "UPDATE product_price SET price = ? WHERE id = ?", newPrice, productId);
        if (updated == 0) {
            throw new EmptyResultDataAccessException("상품이 없습니다. id=" + productId, 1);
        }
        prices.put(productId, newPrice);
    }

    @Scheduled(initialDelay = TTL_SECONDS, fixedDelay = TTL_SECONDS, timeUnit = TimeUnit.SECONDS)
    public void refresh() {
        prices = loadAll();
    }

    private Map<Long, Long> loadAll() {
        Map<Long, Long> loaded = new ConcurrentHashMap<>();
        jdbcTemplate.query("SELECT id, price FROM product_price", rs -> {
            loaded.put(rs.getLong("id"), rs.getLong("price"));
        });
        return loaded;
    }
}
