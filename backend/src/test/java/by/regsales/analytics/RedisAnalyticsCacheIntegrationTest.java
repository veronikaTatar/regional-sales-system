package by.regsales.analytics;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Run against an isolated Redis: REDIS_TEST_PORT=16379 ./mvnw -Dtest=RedisAnalyticsCacheIntegrationTest test */
@EnabledIfEnvironmentVariable(named = "REDIS_TEST_PORT", matches = "\\d+")
class RedisAnalyticsCacheIntegrationTest {
    @Test void roundTripsRecordsExpiresAndInvalidatesOnRealRedis() throws Exception {
        var connection = new LettuceConnectionFactory("127.0.0.1", Integer.parseInt(System.getenv("REDIS_TEST_PORT")));
        connection.afterPropertiesSet();
        try {
            var redis = new StringRedisTemplate(connection);
            var cache = new AnalyticsCache(redis, new ObjectMapper().findAndRegisterModules(), "2s", true);
            cache.invalidateAfterCommit();
            var type = new TypeReference<by.regsales.shipment.ShipmentDtos.Summary>() {};
            var expected = new by.regsales.shipment.ShipmentDtos.Summary(
                    new by.regsales.shipment.ShipmentDtos.SummaryPeriod(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31),
                            List.of(new by.regsales.shipment.ShipmentDtos.MonthlySummary("2025-01", 1L, 2L, 3,
                                    new java.math.BigDecimal("12.500"), new java.math.BigDecimal("125.99")))), null);
            assertThat(cache.remember("real-test", "2025", type, () -> expected)).isEqualTo(expected);
            assertThat(cache.remember("real-test", "2025", type, () -> { throw new AssertionError("Cache miss"); })).isEqualTo(expected);
            var key = redis.keys("regsales:sales-reports:v1:*:real-test:*").stream().findFirst().orElseThrow();
            assertThat(redis.getExpire(key, TimeUnit.MILLISECONDS)).isBetween(1L, 2000L);
            cache.invalidateAfterCommit();
            var empty = new by.regsales.shipment.ShipmentDtos.Summary(null, null);
            assertThat(cache.remember("real-test", "2025", type, () -> empty)).isEqualTo(empty);
            Thread.sleep(2200);
            assertThat(redis.hasKey(key)).isFalse();
            assertThat(cache.remember("real-test", "2025", type, () -> expected)).isEqualTo(expected);
        } finally {
            connection.destroy();
        }
    }
}
