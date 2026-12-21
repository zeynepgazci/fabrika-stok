package com.fabrika.stok.util;

import java.util.Map;

/** Önekli ve sıralı kimlik üretir (ör. SA-000012). Sayaçlar kalıcı veri deposunda tutulur. */
public final class IdGenerator {
    private final Map<String, Long> counters;

    public IdGenerator(Map<String, Long> counters) {
        this.counters = counters;
    }

    public synchronized String next(String prefix) {
        long value = counters.merge(prefix, 1L, Long::sum);
        return String.format("%s-%06d", prefix, value);
    }
}
