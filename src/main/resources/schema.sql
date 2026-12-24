CREATE TABLE IF NOT EXISTS product_price (
    id    BIGINT NOT NULL PRIMARY KEY,
    price BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS cache_version (
    id      TINYINT NOT NULL PRIMARY KEY,
    version BIGINT  NOT NULL
);

INSERT IGNORE INTO cache_version (id, version) VALUES (1, 0);
