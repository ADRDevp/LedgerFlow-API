package com.adrdevp.ledgerflow.account;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

@Component
public class AccountNumberGenerator {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int DIGIT_COUNT = 12;

    public String generate(CurrencyCode currency) {
        StringBuilder sb = new StringBuilder("LF-")
                .append(currency.name())
                .append('-');
        for (int i = 0; i < DIGIT_COUNT; i++) {
            sb.append(SECURE_RANDOM.nextInt(10));
        }
        return sb.toString();
    }
}
