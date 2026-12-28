package com.adrdevp.ledgerflow.health;

import java.util.Map;

public record ComponentHealthStatus(
        String status,
        Map<String, Object> details
) {
}
