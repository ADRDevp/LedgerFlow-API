package com.adrdevp.ledgerflow.fx;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.common.MoneyUtils;
import com.adrdevp.ledgerflow.common.exception.ResourceNotFoundException;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.adrdevp.ledgerflow.fx.dto.FxConversionResponse;
import com.adrdevp.ledgerflow.fx.dto.FxQuoteResponse;
import com.adrdevp.ledgerflow.fx.dto.FxRatesResponse;
import com.adrdevp.ledgerflow.fx.dto.FxSyncResponse;
import com.adrdevp.ledgerflow.observability.LedgerMetrics;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class FxService {

    private static final Logger log = LoggerFactory.getLogger(FxService.class);
    public static final String EXTERNAL_SOURCE = "OPEN_ER_API";
    private static final BigDecimal IDENTITY_RATE = BigDecimal.ONE.setScale(FxRateClient.FX_RATE_SCALE, MoneyUtils.ROUNDING_MODE);

    private final FxRateClient fxRateClient;
    private final FxCacheService fxCacheService;
    private final ExchangeRateRepository exchangeRateRepository;
    private final LedgerMetrics ledgerMetrics;
    private final LedgerFlowProperties properties;

    public FxService(
            FxRateClient fxRateClient,
            FxCacheService fxCacheService,
            ExchangeRateRepository exchangeRateRepository,
            LedgerMetrics ledgerMetrics,
            LedgerFlowProperties properties
    ) {
        this.fxRateClient = fxRateClient;
        this.fxCacheService = fxCacheService;
        this.exchangeRateRepository = exchangeRateRepository;
        this.ledgerMetrics = ledgerMetrics;
        this.properties = properties;
    }

    /**
     * Resolution order:
     * 1. Redis cache ({@code fx:<BASE>:<QUOTE>})
     * 2. External REST API (persists snapshot in {@code exchange_rates} and populates Redis)
     * 3. Latest persisted rate in PostgreSQL ({@code stale = true})
     */
    public FxQuoteResponse resolveRate(CurrencyCode base, CurrencyCode quote) {
        if (base == quote) {
            return new FxQuoteResponse(base, quote, IDENTITY_RATE, "IDENTITY", Instant.now(), false);
        }

        Optional<FxCacheService.CachedFxRate> cached = fxCacheService.get(base, quote);
        if (cached.isPresent()) {
            FxCacheService.CachedFxRate hit = cached.get();
            return new FxQuoteResponse(base, quote, hit.rate(), hit.source(), hit.fetchedAt(), false);
        }

        if (isSyncEnabled()) {
            try {
                Map<CurrencyCode, BigDecimal> fetched = fxRateClient.fetchLatestRatesAsync(base).join();
                Instant now = Instant.now();
                persistAndCache(base, fetched, now);
                BigDecimal rate = fetched.get(quote);
                if (rate != null) {
                    return new FxQuoteResponse(base, quote, rate, EXTERNAL_SOURCE, now, false);
                }
            } catch (Exception ex) {
                log.warn("External FX API failed for {}->{}; falling back to database snapshot: {}",
                        base, quote, safeMessage(ex));
            }
        }

        return loadStaleFallback(base, quote);
    }

    public FxRatesResponse getRates(CurrencyCode base, List<CurrencyCode> quotes) {
        List<CurrencyCode> targetQuotes = (quotes == null || quotes.isEmpty())
                ? Arrays.stream(CurrencyCode.values()).filter(c -> c != base).toList()
                : quotes.stream().distinct().toList();

        List<FxQuoteResponse> resolved = targetQuotes.stream()
                .map(quote -> resolveRate(base, quote))
                .toList();
        return new FxRatesResponse(base, resolved);
    }

    public FxConversionResponse convert(CurrencyCode from, CurrencyCode to, BigDecimal amount) {
        FxQuoteResponse quote = resolveRate(from, to);
        BigDecimal normalizedAmount = MoneyUtils.normalizeStorage(amount);
        BigDecimal converted = MoneyUtils.toDisplay(normalizedAmount.multiply(quote.rate()));
        return new FxConversionResponse(
                from,
                to,
                MoneyUtils.toDisplay(normalizedAmount),
                converted,
                quote.rate(),
                quote.source(),
                quote.fetchedAt(),
                quote.stale()
        );
    }

    public FxSyncResponse forceSync() {
        Instant now = Instant.now();
        List<FxQuoteResponse> syncedQuotes = new ArrayList<>();
        boolean degraded = false;
        StringBuilder failures = new StringBuilder();

        for (CurrencyCode base : CurrencyCode.values()) {
            try {
                Map<CurrencyCode, BigDecimal> fetched = fxRateClient.fetchLatestRatesAsync(base).join();
                persistAndCache(base, fetched, now);
                fetched.forEach((quote, rate) ->
                        syncedQuotes.add(new FxQuoteResponse(base, quote, rate, EXTERNAL_SOURCE, now, false)));
            } catch (Exception ex) {
                degraded = true;
                if (!failures.isEmpty()) {
                    failures.append("; ");
                }
                failures.append(base).append(": ").append(safeMessage(ex));
                log.warn("FX sync failed for base {}; using latest DB fallback rates: {}", base, safeMessage(ex));
                for (CurrencyCode quote : CurrencyCode.values()) {
                    if (quote != base) {
                        syncedQuotes.add(loadStaleFallback(base, quote));
                    }
                }
            }
        }

        String message = degraded
                ? "FX sync completed in degraded mode using fallback rates (" + failures + ")"
                : "FX rates synchronized successfully from " + EXTERNAL_SOURCE;
        int freshCount = (int) syncedQuotes.stream().filter(q -> !q.stale()).count();
        return new FxSyncResponse(freshCount, now, degraded, message, syncedQuotes);
    }

    private void persistAndCache(CurrencyCode base, Map<CurrencyCode, BigDecimal> rates, Instant fetchedAt) {
        List<ExchangeRate> snapshots = new ArrayList<>();
        rates.forEach((quote, rate) -> {
            BigDecimal normalizedRate = rate.setScale(FxRateClient.FX_RATE_SCALE, MoneyUtils.ROUNDING_MODE);
            snapshots.add(new ExchangeRate(
                    UUID.randomUUID(),
                    base.name(),
                    quote.name(),
                    normalizedRate,
                    EXTERNAL_SOURCE,
                    fetchedAt
            ));
            fxCacheService.put(base, quote, normalizedRate, EXTERNAL_SOURCE, fetchedAt);
        });
        exchangeRateRepository.saveAll(snapshots);
    }

    private FxQuoteResponse loadStaleFallback(CurrencyCode base, CurrencyCode quote) {
        ledgerMetrics.recordFxFallback("db_fallback");
        ExchangeRate latest = exchangeRateRepository
                .findTopByBaseCurrencyAndQuoteCurrencyOrderByFetchedAtDesc(base.name(), quote.name())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No exchange rate available for " + base + "->" + quote
                ));
        return new FxQuoteResponse(
                base,
                quote,
                latest.getRate(),
                latest.getSource(),
                latest.getFetchedAt(),
                true
        );
    }

    private boolean isSyncEnabled() {
        return properties.fx() != null && properties.fx().syncEnabled();
    }

    private String safeMessage(Exception ex) {
        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
        String msg = cause.getMessage();
        return (msg == null || msg.isBlank()) ? cause.getClass().getSimpleName() : msg;
    }
}
