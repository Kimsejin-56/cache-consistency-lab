package cachelab.v3;

import cachelab.common.PriceCache;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

public class PriceCacheRepositoryV3 implements PriceCache {

    private static final long CHECK_SECONDS = 30;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private volatile Snapshot snapshot;

    public PriceCacheRepositoryV3(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.snapshot = loadSnapshot(readVersion());
    }

    @Override
    public long getPrice(long productId) {
        Long price = snapshot.prices().get(productId);
        if (price == null) {
            throw new EmptyResultDataAccessException("상품이 없습니다. id=" + productId, 1);
        }
        return price;
    }

    @Override
    public void changePrice(long productId, long newPrice) {
        transactionTemplate.executeWithoutResult(status -> {
            updatePrice(productId, newPrice);
            increaseVersion();
        });
        refreshIfChanged();
    }

    @Scheduled(initialDelay = CHECK_SECONDS, fixedDelay = CHECK_SECONDS, timeUnit = TimeUnit.SECONDS)
    public void refreshIfChanged() {
        long dbVersion = readVersion();
        if (dbVersion != snapshot.version()) {
            snapshot = loadSnapshot(dbVersion);
        }
    }

    // 버전을 데이터보다 먼저 읽어 넘겨받는다: 나중에 읽으면 옛 데이터에 새 버전이 붙어 다시 갱신되지 않음
    private Snapshot loadSnapshot(long versionReadFirst) {
        Map<Long, Long> prices = new HashMap<>();
        jdbcTemplate.query("SELECT id, price FROM product_price", rs -> {
            prices.put(rs.getLong("id"), rs.getLong("price"));
        });
        return new Snapshot(versionReadFirst, prices);
    }

    private long readVersion() {
        return jdbcTemplate.queryForObject("SELECT version FROM cache_version WHERE id = 1", Long.class);
    }

    private void updatePrice(long productId, long newPrice) {
        int updated = jdbcTemplate.update(
                "UPDATE product_price SET price = ? WHERE id = ?", newPrice, productId);
        if (updated == 0) {
            throw new EmptyResultDataAccessException("상품이 없습니다. id=" + productId, 1);
        }
    }

    private void increaseVersion() {
        int updated = jdbcTemplate.update("UPDATE cache_version SET version = version + 1 WHERE id = 1");
        if (updated == 0) {
            throw new IllegalStateException("cache_version 행이 없어 변경을 알릴 수 없습니다.");
        }
    }
}
