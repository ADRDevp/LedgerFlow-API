package com.adrdevp.ledgerflow.audit.dto;

import com.adrdevp.ledgerflow.audit.AuditLog;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Schema(description = "Immutable audit log entry")
public record AuditLogResponse(
        UUID id,
        UUID actorUserId,
        String action,
        String entityType,
        String entityId,
        Map<String, Object> details,
        String ipAddress,
        Instant createdAt
) {

    public static AuditLogResponse from(AuditLog log) {
        return new AuditLogResponse(
                log.getId(),
                log.getActorUserId(),
                log.getAction(),
                log.getEntityType(),
                log.getEntityId(),
                log.getDetails(),
                log.getIpAddress(),
                log.getCreatedAt()
        );
    }
}
