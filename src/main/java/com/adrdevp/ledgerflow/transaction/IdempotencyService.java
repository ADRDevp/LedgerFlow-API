package com.adrdevp.ledgerflow.transaction;

import com.adrdevp.ledgerflow.common.HashUtils;
import com.adrdevp.ledgerflow.common.exception.DuplicateIdempotencyKeyConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class IdempotencyService {

    private static final int MAX_KEY_LENGTH = 128;
    private static final Duration KEY_TTL = Duration.ofHours(24);

    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyKeyRepository idempotencyKeyRepository, ObjectMapper objectMapper) {
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.objectMapper = objectMapper;
    }

    public record CachedResponse(int status, JsonNode body) {
    }

    public String normalizeAndValidateKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("Header 'Idempotency-Key' must not be blank");
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("Header 'Idempotency-Key' must not exceed " + MAX_KEY_LENGTH + " characters");
        }
        return trimmed;
    }

    public String computeRequestHash(String operation, Map<String, Object> payloadFields) {
        Map<String, Object> canonical = new TreeMap<>();
        canonical.put("operation", operation);
        if (payloadFields != null) {
            payloadFields.forEach((key, value) -> canonical.put(key, value != null ? value : ""));
        }
        try {
            String json = objectMapper.writeValueAsString(canonical);
            return HashUtils.sha256Hex(json);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize canonical idempotency payload", ex);
        }
    }

    public Optional<CachedResponse> checkExisting(String key, UUID userId, String requestHash) {
        Optional<IdempotencyKey> existingOpt = idempotencyKeyRepository.findByIdempotencyKeyAndUserId(key, userId);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }

        IdempotencyKey existing = existingOpt.get();
        if (existing.getExpiresAt().isBefore(Instant.now())) {
            idempotencyKeyRepository.delete(existing);
            idempotencyKeyRepository.flush();
            return Optional.empty();
        }

        if (!existing.getRequestHash().equals(requestHash)) {
            throw new DuplicateIdempotencyKeyConflictException(
                    "Idempotency-Key '" + key + "' was already used with a different request payload"
            );
        }
        return Optional.of(new CachedResponse(existing.getResponseStatus(), existing.getResponseBody()));
    }

    public void store(String key, UUID userId, String requestHash, int responseStatus, Object responsePayload) {
        Instant now = Instant.now();
        JsonNode bodyNode = objectMapper.valueToTree(responsePayload);
        IdempotencyKey record = new IdempotencyKey(
                UUID.randomUUID(),
                key,
                userId,
                requestHash,
                responseStatus,
                bodyNode,
                now,
                now.plus(KEY_TTL)
        );
        idempotencyKeyRepository.save(record);
    }

    public <T> T deserialize(JsonNode node, Class<T> targetType) {
        try {
            return objectMapper.treeToValue(node, targetType);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize cached idempotency response", ex);
        }
    }
}
