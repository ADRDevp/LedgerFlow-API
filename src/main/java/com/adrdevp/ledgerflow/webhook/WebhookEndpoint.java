package com.adrdevp.ledgerflow.webhook;

import com.adrdevp.ledgerflow.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpoint {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "target_url", nullable = false, length = 2048)
    private String targetUrl;

    @Column(name = "secret_encrypted_or_hash", nullable = false, length = 512)
    private String secretEncrypted;

    @Column(name = "events", nullable = false, length = 500)
    private String events;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WebhookEndpoint() {
    }

    public WebhookEndpoint(
            UUID id,
            User user,
            String targetUrl,
            String secretEncrypted,
            String events,
            boolean active,
            Instant createdAt
    ) {
        this.id = id;
        this.user = user;
        this.targetUrl = targetUrl;
        this.secretEncrypted = secretEncrypted;
        this.events = events;
        this.active = active;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public String getTargetUrl() {
        return targetUrl;
    }

    public String getSecretEncrypted() {
        return secretEncrypted;
    }

    public String getEvents() {
        return events;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
