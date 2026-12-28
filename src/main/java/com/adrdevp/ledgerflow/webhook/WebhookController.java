package com.adrdevp.ledgerflow.webhook;

import com.adrdevp.ledgerflow.common.ClientIpResolver;
import com.adrdevp.ledgerflow.security.AuthenticatedUser;
import com.adrdevp.ledgerflow.webhook.dto.CreateWebhookRequest;
import com.adrdevp.ledgerflow.webhook.dto.WebhookCreatedResponse;
import com.adrdevp.ledgerflow.webhook.dto.WebhookDeliveryPageResponse;
import com.adrdevp.ledgerflow.webhook.dto.WebhookEndpointResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webhooks")
@Tag(name = "06. Webhooks", description = "Outgoing HMAC-SHA256 signed webhook subscriptions and delivery logs")
public class WebhookController {

    private final WebhookService webhookService;
    private final ClientIpResolver clientIpResolver;

    public WebhookController(WebhookService webhookService, ClientIpResolver clientIpResolver) {
        this.webhookService = webhookService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @Operation(summary = "Register a webhook endpoint (returns signing secret once)")
    public ResponseEntity<WebhookCreatedResponse> create(
            @Valid @RequestBody CreateWebhookRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        WebhookCreatedResponse response = webhookService.create(
                request,
                principal,
                clientIpResolver.resolve(servletRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @Operation(summary = "List registered webhook endpoints")
    public ResponseEntity<List<WebhookEndpointResponse>> list(@AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(webhookService.list(principal));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    @Operation(summary = "Delete a webhook endpoint")
    public ResponseEntity<Void> delete(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest servletRequest
    ) {
        webhookService.delete(id, principal, clientIpResolver.resolve(servletRequest));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/deliveries")
    @Operation(summary = "Get paginated webhook delivery history")
    public ResponseEntity<WebhookDeliveryPageResponse> getDeliveries(
            @PathVariable UUID id,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        return ResponseEntity.ok(webhookService.getDeliveries(id, pageable, principal));
    }
}
