package com.adrdevp.ledgerflow.fx;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Resilient HTTP client for the external FX rates REST API (e.g. {@code https://open.er-api.com/v6/latest}),
 * protected by Resilience4j CircuitBreaker, Retry, and TimeLimiter.
 */
@Component
public class FxRateClient {

    public static final int FX_RATE_SCALE = 8;

    private final RestClient fxRestClient;
    private final Executor fxTaskExecutor;
    private final boolean baseUrlEndsWithLatest;

    public FxRateClient(
            @Qualifier("fxRestClient") RestClient fxRestClient,
            @Qualifier("fxTaskExecutor") Executor fxTaskExecutor,
            LedgerFlowProperties properties
    ) {
        this.fxRestClient = fxRestClient;
        this.fxTaskExecutor = fxTaskExecutor;
        String baseUrl = (properties.fx() != null && properties.fx().apiBaseUrl() != null)
                ? properties.fx().apiBaseUrl().trim().replaceAll("/+$", "")
                : "";
        this.baseUrlEndsWithLatest = baseUrl.endsWith("/latest");
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExternalFxResponse(String result, Map<String, BigDecimal> rates) {
    }

    @TimeLimiter(name = "fxProvider")
    @Retry(name = "fxProvider")
    @CircuitBreaker(name = "fxProvider")
    public CompletableFuture<Map<CurrencyCode, BigDecimal>> fetchLatestRatesAsync(CurrencyCode base) {
        return CompletableFuture.supplyAsync(() -> fetchLatestRatesSync(base), fxTaskExecutor);
    }

    private Map<CurrencyCode, BigDecimal> fetchLatestRatesSync(CurrencyCode base) {
        String path = baseUrlEndsWithLatest ? "/" + base.name() : "/latest/" + base.name();
        ExternalFxResponse response = fxRestClient.get()
                .uri(path)
                .retrieve()
                .body(ExternalFxResponse.class);

        if (response == null || response.rates() == null || response.rates().isEmpty()) {
            throw new IllegalStateException("External FX provider returned an empty payload for base " + base);
        }

        Map<CurrencyCode, BigDecimal> filtered = new EnumMap<>(CurrencyCode.class);
        for (CurrencyCode quote : CurrencyCode.values()) {
            if (quote == base) {
                continue;
            }
            BigDecimal rawRate = response.rates().get(quote.name());
            if (rawRate == null || rawRate.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalStateException(
                        "External FX provider returned invalid rate for " + base + "->" + quote
                );
            }
            filtered.put(quote, rawRate.setScale(FX_RATE_SCALE, MoneyUtils.ROUNDING_MODE));
        }
        return filtered;
    }
}
