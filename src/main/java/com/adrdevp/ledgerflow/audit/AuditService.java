package com.adrdevp.ledgerflow.audit;

import com.adrdevp.ledgerflow.audit.dto.AuditLogPageResponse;
import com.adrdevp.ledgerflow.audit.dto.AuditLogResponse;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public AuditLog record(
            UUID actorUserId,
            String action,
            String entityType,
            String entityId,
            Map<String, Object> details,
            String ipAddress
    ) {
        AuditLog entry = new AuditLog(
                UUID.randomUUID(),
                actorUserId,
                action,
                entityType,
                entityId,
                details,
                ipAddress,
                Instant.now()
        );
        return auditLogRepository.save(entry);
    }

    @Transactional(readOnly = true)
    public AuditLogPageResponse searchLogs(
            UUID actorUserId,
            String action,
            String entityType,
            Instant from,
            Instant to,
            Pageable pageable
    ) {
        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (actorUserId != null) {
                predicates.add(cb.equal(root.get("actorUserId"), actorUserId));
            }
            if (action != null && !action.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("action")), action.trim().toUpperCase()));
            }
            if (entityType != null && !entityType.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("entityType")), entityType.trim().toUpperCase()));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<AuditLog> page = auditLogRepository.findAll(spec, pageable);
        List<AuditLogResponse> items = page.getContent().stream()
                .map(AuditLogResponse::from)
                .toList();
        return new AuditLogPageResponse(
                items,
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
