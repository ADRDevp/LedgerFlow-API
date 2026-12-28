package com.adrdevp.ledgerflow.fx;

import com.adrdevp.ledgerflow.account.CurrencyCode;
import com.adrdevp.ledgerflow.fx.dto.FxConversionResponse;
import com.adrdevp.ledgerflow.fx.dto.FxRatesResponse;
import com.adrdevp.ledgerflow.fx.dto.FxSyncResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/fx")
@Validated
@Tag(name = "05. FX Rates", description = "Resilient exchange rates, conversions, and manual sync")
public class FxController {

    private final FxService fxService;

    public FxController(FxService fxService) {
        this.fxService = fxService;
    }

    @GetMapping("/rates")
    @Operation(summary = "Get exchange rates for a base currency and optional comma-separated quote list")
    public ResponseEntity<FxRatesResponse> getRates(
            @RequestParam(defaultValue = "USD") CurrencyCode base,
            @RequestParam(required = false) String quotes
    ) {
        List<CurrencyCode> parsedQuotes = parseQuotes(quotes);
        return ResponseEntity.ok(fxService.getRates(base, parsedQuotes));
    }

    @GetMapping("/convert")
    @Operation(summary = "Convert an amount between two supported currencies")
    public ResponseEntity<FxConversionResponse> convert(
            @RequestParam CurrencyCode from,
            @RequestParam CurrencyCode to,
            @RequestParam
            @DecimalMin(value = "0.01", message = "Amount must be at least 0.01")
            @Digits(integer = 15, fraction = 2, message = "Amount must have at most 15 integer digits and 2 decimals")
            BigDecimal amount
    ) {
        return ResponseEntity.ok(fxService.convert(from, to, amount));
    }

    @PostMapping("/sync")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Force immediate synchronization of FX rates (ADMIN only)")
    public ResponseEntity<FxSyncResponse> sync() {
        return ResponseEntity.ok(fxService.forceSync());
    }

    private List<CurrencyCode> parseQuotes(String quotes) {
        if (quotes == null || quotes.isBlank()) {
            return List.of();
        }
        return Arrays.stream(quotes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return CurrencyCode.valueOf(s.toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException ex) {
                        throw new IllegalArgumentException("Unsupported currency code: " + s);
                    }
                })
                .toList();
    }
}
