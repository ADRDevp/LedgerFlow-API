package com.adrdevp.ledgerflow.webhook;

import com.adrdevp.ledgerflow.audit.AuditService;
import com.adrdevp.ledgerflow.common.exception.ResourceNotFoundException;
import com.adrdevp.ledgerflow.security.AuthenticatedUser;
import com.adrdevp.ledgerflow.user.User;
import com.adrdevp.ledgerflow.user.UserRepository;
import com.adrdevp.ledgerflow.webhook.dto.CreateWebhookRequest;
import com.adrdevp.ledgerflow.webhook.dto.WebhookCreatedResponse;
import com.adrdevp.ledgerflow.webhook.dto.WebhookDeliveryPageResponse;
import com.adrdevp.ledgerflow.webhook.dto.WebhookDeliveryResponse;
import com.adrdevp.ledgerflow.webhook.dto.WebhookEndpointResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WebhookService {

    private final WebhookEndpointRepository endpointRepository;
    private final WebhookDeliveryRepository deliveryRepository;
    private final UserRepository userRepository;
    private final WebhookUrlValidator urlValidator;
    private final WebhookCryptoService cryptoService;
    private final AuditService auditService;

    public WebhookService(
            WebhookEndpointRepository endpointRepository,
            WebhookDeliveryRepository deliveryRepository,
            UserRepository userRepository,
            WebhookUrlValidator urlValidator,
            WebhookCryptoService cryptoService,
            AuditService auditService
    ) {
        this.endpointRepository = endpointRepository;
        this.deliveryRepository = deliveryRepository;
        this.userRepository = userRepository;
        this.urlValidator = urlValidator;
        this.cryptoService = cryptoService;
        this.auditService = auditService;
    }

    @Transactional
    public WebhookCreatedResponse create(CreateWebhookRequest request, AuthenticatedUser principal, String ipAddress) {
        String normalizedUrl = urlValidator.validateAndNormalize(request.targetUrl());
        User owner = userRepository.findById(principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<WebhookEventType> sortedEvents = request.events().stream().sorted().toList();
        String joinedEvents = sortedEvents.stream().map(Enum::name).collect(Collectors.joining(","));

        String plaintextSecret = cryptoService.generateSecret();
        String encryptedSecret = cryptoService.encryptSecret(plaintextSecret);

        WebhookEndpoint endpoint = new WebhookEndpoint(
                UUID.randomUUID(),
                owner,
                normalizedUrl,
                encryptedSecret,
                joinedEvents,
                true,
                Instant.now()
        );
        endpoint = endpointRepository.save(endpoint);

        auditService.record(
                principal.id(),
                "WEBHOOK_CREATED",
                "WEBHOOK_ENDPOINT",
                endpoint.getId().toString(),
                Map.of("targetUrl", endpoint.getTargetUrl(), "events", joinedEvents),
                ipAddress
        );

        return new WebhookCreatedResponse(
                endpoint.getId(),
                owner.getId(),
                endpoint.getTargetUrl(),
                sortedEvents,
                endpoint.isActive(),
                endpoint.getCreatedAt(),
                plaintextSecret
        );
    }

    @Transactional(readOnly = true)
    public List<WebhookEndpointResponse> list(AuthenticatedUser principal) {
        List<WebhookEndpoint> endpoints = principal.isAuditorOrAdmin()
                ? endpointRepository.findAllByOrderByCreatedAtDesc()
                : endpointRepository.findAllByUserIdOrderByCreatedAtDesc(principal.id());
        return endpoints.stream().map(WebhookEndpointResponse::from).toList();
    }

    @Transactional
    public void delete(UUID endpointId, AuthenticatedUser principal, String ipAddress) {
        WebhookEndpoint endpoint = endpointRepository.findById(endpointId)
                .orElseThrow(() -> new ResourceNotFoundException("Webhook endpoint not found"));
        if (!principal.isAdmin() && !endpoint.getUser().getId().equals(principal.id())) {
            throw new AccessDeniedException("You do not have permission to delete this webhook endpoint");
        }
        endpointRepository.delete(endpoint);

        auditService.record(
                principal.id(),
                "WEBHOOK_DELETED",
                "WEBHOOK_ENDPOINT",
                endpointId.toString(),
                Map.of("targetUrl", endpoint.getTargetUrl()),
                ipAddress
        );
    }

    @Transactional(readOnly = true)
    public WebhookDeliveryPageResponse getDeliveries(UUID endpointId, Pageable pageable, AuthenticatedUser principal) {
        WebhookEndpoint endpoint = endpointRepository.findById(endpointId)
                .orElseThrow(() -> new ResourceNotFoundException("Webhook endpoint not found"));
        if (!principal.isAuditorOrAdmin() && !endpoint.getUser().getId().equals(principal.id())) {
            throw new AccessDeniedException("You do not have access to this webhook endpoint's deliveries");
        }

        Page<WebhookDelivery> page = deliveryRepository.findAllByEndpointIdOrderByCreatedAtDesc(endpointId, pageable);
        List<WebhookDeliveryResponse> items = page.getContent().stream()
                .map(WebhookDeliveryResponse::from)
                .toList();
        return new WebhookDeliveryPageResponse(
                items,
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
