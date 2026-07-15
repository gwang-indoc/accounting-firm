package com.gwhaitech.accountingfirm.audit.service;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditServiceStaticsTest {

    @Test
    void diff_recordsOnlyChangedFields() {
        Map<String, Object> old = new LinkedHashMap<>();
        Map<String, Object> updated = new LinkedHashMap<>();

        AuditService.diff(old, updated, "name", "Acme", "Acme Inc.");
        AuditService.diff(old, updated, "phone", "555", "555");
        AuditService.diff(old, updated, "email", null, "a@b.com");

        assertThat(old).containsOnlyKeys("name", "email");
        assertThat(old).containsEntry("name", "Acme");
        assertThat(old).containsEntry("email", null);
        assertThat(updated).containsEntry("name", "Acme Inc.");
        assertThat(updated).containsEntry("email", "a@b.com");
        assertThat(updated).doesNotContainKey("phone");
    }

    @Test
    void maskEmail_keepsFirstCharAndDomain() {
        assertThat(AuditService.maskEmail("marc@outlook.com")).isEqualTo("m***@outlook.com");
        assertThat(AuditService.maskEmail(null)).isEqualTo("unknown");
        assertThat(AuditService.maskEmail("  ")).isEqualTo("unknown");
        assertThat(AuditService.maskEmail("@nodomain")).isEqualTo("***");
    }
}
