package com.gwhaitech.accountingfirm.audit.dto;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditLog;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;

import java.time.Instant;
import java.util.Map;

public record AuditLogDto(
        Long id,
        Instant performedAt,
        Long performedBy,
        String actorEmail,
        String actorRole,
        AuditAction action,
        AuditResourceType resourceType,
        Long resourceId,
        Long clientId,
        String ipAddress,
        String userAgent,
        String description,
        Map<String, Object> oldValues,
        Map<String, Object> newValues
) {
    public static AuditLogDto from(AuditLog log) {
        return new AuditLogDto(log.getId(), log.getPerformedAt(), log.getPerformedBy(),
                log.getActorEmail(), log.getActorRole(), log.getAction(), log.getResourceType(),
                log.getResourceId(), log.getClientId(), log.getIpAddress(), log.getUserAgent(),
                log.getDescription(), log.getOldValues(), log.getNewValues());
    }
}
