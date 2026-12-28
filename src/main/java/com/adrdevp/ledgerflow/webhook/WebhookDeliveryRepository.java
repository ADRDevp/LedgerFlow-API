package com.adrdevp.ledgerflow.webhook;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    Page<WebhookDelivery> findAllByEndpointIdOrderByCreatedAtDesc(UUID endpointId, Pageable pageable);

    @Query("select d from WebhookDelivery d join fetch d.endpoint where d.id = :id")
    Optional<WebhookDelivery> findByIdWithEndpoint(@Param("id") UUID id);

    List<WebhookDelivery> findAllByStatusAndAttemptCountLessThanAndNextRetryAtLessThanEqual(
            WebhookDeliveryStatus status,
            int maxAttempts,
            Instant now
    );

    long countByStatus(WebhookDeliveryStatus status);
}
