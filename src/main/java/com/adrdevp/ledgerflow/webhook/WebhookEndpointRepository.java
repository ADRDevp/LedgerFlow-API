package com.adrdevp.ledgerflow.webhook;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

    List<WebhookEndpoint> findAllByUserIdOrderByCreatedAtDesc(UUID userId);

    List<WebhookEndpoint> findAllByOrderByCreatedAtDesc();

    List<WebhookEndpoint> findAllByActiveTrueAndUserIdIn(Collection<UUID> userIds);
}
