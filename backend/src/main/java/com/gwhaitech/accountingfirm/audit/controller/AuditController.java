package com.gwhaitech.accountingfirm.audit.controller;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.dto.AuditPageDto;
import com.gwhaitech.accountingfirm.audit.dto.AuditSearchFilters;
import com.gwhaitech.accountingfirm.audit.service.AuditQueryService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Admin-only (covered by the /api/admin/** hasRole(ADMIN) matcher in SecurityConfig). Read-only. */
@RestController
@RequestMapping("/api/admin/audit")
public class AuditController {

    private final AuditQueryService auditQueryService;

    public AuditController(AuditQueryService auditQueryService) {
        this.auditQueryService = auditQueryService;
    }

    @GetMapping
    public AuditPageDto search(
            @RequestParam(required = false) List<AuditAction> action,
            @RequestParam(required = false) AuditResourceType resourceType,
            @RequestParam(required = false) Long performedBy,
            @RequestParam(required = false) Long clientId,
            @RequestParam(required = false) String actorEmail,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant dateTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return auditQueryService.search(new AuditSearchFilters(
                action, resourceType, performedBy, clientId, actorEmail, q, dateFrom, dateTo), page, size);
    }

    @GetMapping("/clients/{clientId}")
    public AuditPageDto forClient(
            @PathVariable Long clientId,
            @RequestParam(required = false) List<AuditAction> action,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return auditQueryService.search(new AuditSearchFilters(
                action, null, null, clientId, null, null, null, null), page, size);
    }

    @GetMapping("/users/{userId}")
    public AuditPageDto forUser(
            @PathVariable Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return auditQueryService.search(new AuditSearchFilters(
                null, null, userId, null, null, null, null, null), page, size);
    }
}
