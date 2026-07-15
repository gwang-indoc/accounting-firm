package com.gwhaitech.accountingfirm.audit.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditLog;
import com.gwhaitech.accountingfirm.audit.domain.AuditLogRepository;
import com.gwhaitech.accountingfirm.audit.dto.AuditLogDto;
import com.gwhaitech.accountingfirm.audit.dto.AuditPageDto;
import com.gwhaitech.accountingfirm.audit.dto.AuditSearchFilters;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class AuditQueryService {

    private static final int MAX_PAGE_SIZE = 200;

    private final AuditLogRepository auditLogRepository;

    public AuditQueryService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(readOnly = true)
    public AuditPageDto search(AuditSearchFilters filters, int page, int size) {
        int cappedSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        PageRequest pageRequest = PageRequest.of(Math.max(page, 0), cappedSize,
                Sort.by(Sort.Direction.DESC, "performedAt").and(Sort.by(Sort.Direction.DESC, "id")));

        Page<AuditLog> result = auditLogRepository.findAll(toSpecification(filters), pageRequest);
        return new AuditPageDto(
                result.getContent().stream().map(AuditLogDto::from).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements());
    }

    private Specification<AuditLog> toSpecification(AuditSearchFilters f) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (f.actions() != null && !f.actions().isEmpty()) {
                predicates.add(root.get("action").in(f.actions()));
            }
            if (f.resourceType() != null) {
                predicates.add(cb.equal(root.get("resourceType"), f.resourceType()));
            }
            if (f.performedBy() != null) {
                predicates.add(cb.equal(root.get("performedBy"), f.performedBy()));
            }
            if (f.clientId() != null) {
                predicates.add(cb.equal(root.get("clientId"), f.clientId()));
            }
            if (f.actorEmail() != null && !f.actorEmail().isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("actorEmail")),
                        "%" + f.actorEmail().toLowerCase() + "%"));
            }
            if (f.q() != null && !f.q().isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("description")),
                        "%" + f.q().toLowerCase() + "%"));
            }
            if (f.dateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("performedAt"), f.dateFrom()));
            }
            if (f.dateTo() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("performedAt"), f.dateTo()));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
