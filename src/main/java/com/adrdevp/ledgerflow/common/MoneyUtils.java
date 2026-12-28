package com.adrdevp.ledgerflow.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class MoneyUtils {

    public static final int STORAGE_SCALE = 4;
    public static final int DISPLAY_SCALE = 2;
    public static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_EVEN;

    private MoneyUtils() {
    }

    public static BigDecimal zeroStorage() {
        return BigDecimal.ZERO.setScale(STORAGE_SCALE, ROUNDING_MODE);
    }

    public static BigDecimal normalizeStorage(BigDecimal amount) {
        if (amount == null) {
            throw new IllegalArgumentException("Monetary amount must not be null");
        }
        return amount.setScale(STORAGE_SCALE, ROUNDING_MODE);
    }

    public static BigDecimal toDisplay(BigDecimal amount) {
        if (amount == null) {
            throw new IllegalArgumentException("Monetary amount must not be null");
        }
        return amount.setScale(DISPLAY_SCALE, ROUNDING_MODE);
    }
}
