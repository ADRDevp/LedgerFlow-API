package com.adrdevp.ledgerflow.auth.dto;

import com.adrdevp.ledgerflow.user.Role;
import com.adrdevp.ledgerflow.user.User;
import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        String fullName,
        String email,
        Role role,
        boolean enabled,
        Instant createdAt
) {

    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole(),
                user.isEnabled(),
                user.getCreatedAt()
        );
    }
}
