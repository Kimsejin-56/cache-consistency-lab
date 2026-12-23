package cachelab.common;

public interface PriceCache {

    long getPrice(long productId);

    void changePrice(long productId, long newPrice);
}
