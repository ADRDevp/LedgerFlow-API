package com.adrdevp.ledgerflow.fx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.adrdevp.ledgerflow.fx.dto.FxQuoteResponse;
import com.adrdevp.ledgerflow.observability.LedgerMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FxServiceResilienceTest {

    @Mock
    private FxRateClient fxRateClient;

    @Mock
    private FxCacheService fxCacheService;

    @Mock
    private ExchangeRateRepository exchangeRateRepository;

    @Test
    void fallsBackToPersistedDatabaseRateAndIncrementsMetricWhenExternalApiFails() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        LedgerMetrics metrics = new LedgerMetrics(meterRegistry);
        LedgerFlowProperties properties = new LedgerFlowProperties(
                null,
                new LedgerFlowProperties.Fx("https://open.er-api.com/v6/latest", true, 30, 2500, 3500),
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
        FxService fxService = new FxService(fxRateClient, fxCacheService, exchangeRateRepository, metrics, properties);

        Instant snapshotTime = Instant.parse("2026-12-28T10:00:00Z");
        when(fxCacheService.get(CurrencyCode.USD, CurrencyCode.DOP)).thenReturn(Optional.empty());
        when(fxRateClient.fetchLatestRatesAsync(CurrencyCode.USD))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("503 Service Unavailable")));
        when(exchangeRateRepository.findTopByBaseCurrencyAndQuoteCurrencyOrderByFetchedAtDesc("USD", "DOP"))
                .thenReturn(Optional.of(new ExchangeRate(
                        UUID.randomUUID(),
                        "USD",
                        "DOP",
                        new BigDecimal("60.50000000"),
                        "SEED_FALLBACK",
                        snapshotTime
                )));

        FxQuoteResponse quote = fxService.resolveRate(CurrencyCode.USD, CurrencyCode.DOP);

        assertThat(quote.stale()).isTrue();
        assertThat(quote.source()).isEqualTo("SEED_FALLBACK");
        assertThat(quote.rate()).isEqualTo(new BigDecimal("60.50000000"));
        assertThat(quote.fetchedAt()).isEqualTo(snapshotTime);
        assertThat(meterRegistry.counter(LedgerMetrics.FX_FALLBACK_TOTAL, "reason", "db_fallback").count())
                .isEqualTo(1.0);
    }
}
