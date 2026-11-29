package by.regsales.analytics;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.HashMap;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnalyticsCacheTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final HashMap<String, String> stored = new HashMap<>();
    private final AnalyticsCache cache = new AnalyticsCache(redis, new ObjectMapper().findAndRegisterModules(), "15m", true);
    private static final TypeReference<Optional<by.regsales.shipment.ShipmentDtos.Summary>> TYPE = new TypeReference<>() {};

    AnalyticsCacheTest() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenAnswer(call -> stored.get(call.getArgument(0)));
        doAnswer(call -> { stored.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(values).set(anyString(), anyString(), any(Duration.class));
        doAnswer(call -> { stored.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(values).set(anyString(), anyString());
    }

    @Test void reusesTypedJsonAndSetsTtl() {
        var calls = new AtomicInteger();
        var expected = report();
        assertThat(cache.remember("shipment-summary", "2025", TYPE, () -> { calls.incrementAndGet(); return expected; })).isEqualTo(expected);
        assertThat(cache.remember("shipment-summary", "2025", TYPE, () -> { calls.incrementAndGet(); return Optional.empty(); })).isEqualTo(expected);
        assertThat(calls).hasValue(1);
        verify(values).set(anyString(), anyString(), eq(Duration.ofMinutes(15)));
        assertThat(cache.remember("shipment-summary", "2024", TYPE, Optional::empty)).isEmpty();
    }

    @Test void committedChangeInvalidatesButRollbackDoesNot() {
        cache.remember("shipment-summary", "2025", TYPE, AnalyticsCacheTest::report);
        transaction(false, cache::invalidateAfterCommit);
        assertThat(cache.remember("shipment-summary", "2025", TYPE, Optional::empty)).isEqualTo(report());
        transaction(true, cache::invalidateAfterCommit);
        assertThat(cache.remember("shipment-summary", "2025", TYPE, Optional::empty)).isEmpty();
    }

    @Test void rolledBackReadsDoNotPopulateCache() {
        transaction(false, () -> cache.remember("shipment-summary", "2025", TYPE, AnalyticsCacheTest::report));
        assertThat(stored).isEmpty();
    }

    @Test void concurrentOldReaderCannotPopulateNewGeneration() {
        cache.remember("shipment-summary", "2025", TYPE, () -> {
            cache.invalidateAfterCommit();
            return report();
        });
        assertThat(cache.remember("shipment-summary", "2025", TYPE, Optional::empty)).isEmpty();
    }

    @Test void unavailableRedisFallsBackAndApplicationErrorsPropagate() {
        when(values.get(anyString())).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("offline"));
        assertThat(cache.remember("shipment-summary", "2025", TYPE, AnalyticsCacheTest::report)).isEqualTo(report());
        assertThatThrownBy(() -> cache.remember("shipment-summary", "2025", TYPE, () -> { throw new IllegalArgumentException("invalid input"); }))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("invalid input");
    }

    @Test void writeFailureDoesNotFailRequest() {
        doThrow(new org.springframework.data.redis.RedisConnectionFailureException("offline"))
                .when(values).set(anyString(), anyString(), any(Duration.class));
        assertThat(cache.remember("shipment-summary", "2025", TYPE, AnalyticsCacheTest::report)).isEqualTo(report());
    }

    private static Optional<by.regsales.shipment.ShipmentDtos.Summary> report() {
        return Optional.of(new by.regsales.shipment.ShipmentDtos.Summary(
                new by.regsales.shipment.ShipmentDtos.SummaryPeriod(java.time.LocalDate.of(2025, 1, 1),
                        java.time.LocalDate.of(2025, 1, 31), java.util.List.of()), null));
    }

    private static void transaction(boolean commit, Runnable action) {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            action.run();
            if (commit) TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
