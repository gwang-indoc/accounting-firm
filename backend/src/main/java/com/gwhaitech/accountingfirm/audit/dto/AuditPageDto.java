package com.gwhaitech.accountingfirm.audit.dto;

import java.util.List;

public record AuditPageDto(
        List<AuditLogDto> content,
        int page,
        int size,
        long totalElements
) {
}
