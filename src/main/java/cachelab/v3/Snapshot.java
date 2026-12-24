package cachelab.v3;

import java.util.Map;

record Snapshot(long version, Map<Long, Long> prices) {
}
