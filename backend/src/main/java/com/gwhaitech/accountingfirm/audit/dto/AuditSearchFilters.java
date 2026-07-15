package com.gwhaitech.accountingfirm.audit.dto;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;

import java.time.Instant;
import java.util.List;

/** All fields nullable — a null filter is not applied. */
public record AuditSearchFilters(
        List<AuditAction> actions,
        AuditResourceType resourceType,
        Long performedBy,
        Long clientId,
        String actorEmail,      // contains, case-insensitive
        String q,               // description contains, case-insensitive
        Instant dateFrom,
        Instant dateTo
) {
}
