package by.regsales.analytics;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;

/** Typed JSON cache: entities and Java class names are never deserialized from Redis. */
@Component
public class AnalyticsCache {
    private static final Logger log = LoggerFactory.getLogger(AnalyticsCache.class);
    private static final String PREFIX = "regsales:sales-reports:v1:";
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final Duration ttl;
    private final boolean enabled;

    public AnalyticsCache(StringRedisTemplate redis, ObjectMapper json,
                          @Value("${app.analytics-cache.ttl:15m}") String configuredTtl,
                          @Value("${app.analytics-cache.enabled:true}") boolean enabled) {
        var ttl = DurationStyle.detectAndParse(configuredTtl);
        if (ttl.isZero() || ttl.isNegative()) throw new IllegalArgumentException("Analytics cache TTL must be positive");
        this.redis = redis;
        this.json = json;
        this.ttl = ttl;
        this.enabled = enabled;
    }

    public <T> T remember(String name, Object input, TypeReference<T> type, Supplier<T> load) {
        if (!enabled) return load.get();
        final String key;
        try {
            // Capture before loading: concurrent old readers cannot refill the new generation.
            var generation = redis.opsForValue().get(PREFIX + "generation");
            key = PREFIX + (generation == null ? "initial" : generation) + ":" + name + ":"
                    + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));
            var cached = redis.opsForValue().get(key);
            if (cached != null) return json.readValue(cached, type);
        } catch (Exception error) {
            log.warn("Analytics cache read failed; using source data: {}", error.toString());
            return load.get();
        }
        T value = load.get(); // Propagate application errors without caching them.
        afterCommit(() -> {
            try {
                redis.opsForValue().set(key, json.writeValueAsString(value), ttl);
            } catch (Exception error) {
                log.warn("Analytics cache write failed: {}", error.toString());
            }
        });
        return value;
    }

    /** Committed shipment/plan changes switch generations; old entries expire within TTL. */
    public void invalidateAfterCommit() {
        if (!enabled) return;
        afterCommit(() -> {
            try {
                redis.opsForValue().set(PREFIX + "generation", UUID.randomUUID().toString());
            } catch (Exception error) {
                log.warn("Analytics cache invalidation failed; entries expire within {}: {}", ttl, error.toString());
            }
        });
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { action.run(); }
            });
        } else {
            action.run();
        }
    }
}
