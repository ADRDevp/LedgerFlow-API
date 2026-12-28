package com.adrdevp.ledgerflow.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class LedgerMathTest {

    @Test
    void appliesHalfEvenBankersRoundingConsistently() {
        assertThat(MoneyUtils.toDisplay(new BigDecimal("10.005"))).isEqualTo(new BigDecimal("10.00"));
        assertThat(MoneyUtils.toDisplay(new BigDecimal("10.015"))).isEqualTo(new BigDecimal("10.02"));
        assertThat(MoneyUtils.toDisplay(new BigDecimal("10.025"))).isEqualTo(new BigDecimal("10.02"));
        assertThat(MoneyUtils.toDisplay(new BigDecimal("10.035"))).isEqualTo(new BigDecimal("10.04"));
        assertThat(MoneyUtils.normalizeStorage(new BigDecimal("123.45678")))
                .isEqualTo(new BigDecimal("123.4568"));
        assertThat(MoneyUtils.normalizeStorage(new BigDecimal("123.45675")))
                .isEqualTo(new BigDecimal("123.4568"));
        assertThat(MoneyUtils.normalizeStorage(new BigDecimal("123.45665")))
                .isEqualTo(new BigDecimal("123.4566"));
    }

    @Test
    void computesCrossCurrencyConversionWithExactBigDecimal() {
        BigDecimal sourceUsd = MoneyUtils.normalizeStorage(new BigDecimal("100.00"));
        BigDecimal usdToDop = new BigDecimal("60.50000000");

        BigDecimal targetDop = MoneyUtils.normalizeStorage(sourceUsd.multiply(usdToDop));
        assertThat(targetDop).isEqualTo(new BigDecimal("6050.0000"));
        assertThat(MoneyUtils.toDisplay(targetDop)).isEqualTo(new BigDecimal("6050.00"));

        BigDecimal inverseRate = BigDecimal.ONE.divide(usdToDop, 8, MoneyUtils.ROUNDING_MODE);
        BigDecimal roundTripUsd = MoneyUtils.toDisplay(targetDop.multiply(inverseRate));
        assertThat(roundTripUsd).isEqualTo(new BigDecimal("100.00"));
    }

    @Test
    void rejectsNullAmounts() {
        assertThatThrownBy(() -> MoneyUtils.normalizeStorage(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MoneyUtils.toDisplay(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
