package com.adrdevp.ledgerflow.fx;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, UUID> {

    Optional<ExchangeRate> findTopByBaseCurrencyAndQuoteCurrencyOrderByFetchedAtDesc(
            String baseCurrency,
            String quoteCurrency
    );
}
