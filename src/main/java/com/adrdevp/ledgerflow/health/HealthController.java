package com.adrdevp.ledgerflow.health;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "01. Health", description = "System dependency health diagnostics (PostgreSQL, Redis, FX)")
public class HealthController {

    private final HealthCheckService healthCheckService;

    public HealthController(HealthCheckService healthCheckService) {
        this.healthCheckService = healthCheckService;
    }

    @GetMapping("/health")
    @Operation(summary = "Check PostgreSQL, Redis, and FX provider status")
    public ResponseEntity<SystemHealthResponse> health() {
        SystemHealthResponse response = healthCheckService.checkHealth();
        HttpStatus status = HealthCheckService.STATUS_DOWN.equals(response.status())
                ? HttpStatus.SERVICE_UNAVAILABLE
                : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }
}
