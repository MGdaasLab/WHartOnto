package com.mgdaas.whartonto.identity.model;

import java.time.LocalDateTime;
import java.util.UUID;

public record SystemRoleAssignment(
        UUID userId,
        String roleSource,
        String systemRole,
        String sourceReference,
        int assignmentVersion,
        LocalDateTime synchronizedAt,
        LocalDateTime updatedAt
) {
    public SystemRoleAssignment(UUID userId, String roleSource, String systemRole,
                                String sourceReference, Integer assignmentVersion,
                                LocalDateTime synchronizedAt, LocalDateTime updatedAt) {
        this(userId, roleSource, systemRole, sourceReference,
                assignmentVersion == null ? 0 : assignmentVersion,
                synchronizedAt, updatedAt);
    }
}
