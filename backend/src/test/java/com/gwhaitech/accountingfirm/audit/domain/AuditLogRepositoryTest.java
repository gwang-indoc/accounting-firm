package com.gwhaitech.accountingfirm.audit.domain;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5432/accounting_firm",
        "spring.datasource.username=postgres",
        "spring.datasource.password=postgres",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
class AuditLogRepositoryTest {

    @Autowired
    AuditLogRepository repo;

    @Autowired
    TestEntityManager em;

    @BeforeEach
    void cleanup() {
        repo.deleteAll();
    }

    private AuditLog entry() {
        AuditLog log = new AuditLog();
        log.setActorRole("ADMIN");
        log.setActorEmail("admin@test.com");
        log.setAction(AuditAction.CLIENT_UPDATED);
        log.setResourceType(AuditResourceType.CLIENT);
        log.setResourceId(42L);
        log.setClientId(42L);
        log.setDescription("Client updated");
        return log;
    }

    @Test
    void persistsAndReadsBackJsonbMaps() {
        AuditLog log = entry();
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("name", "Tremblay Const.");
        old.put("fiscalYearEndDay", 31);
        Map<String, Object> updated = new LinkedHashMap<>();
        updated.put("name", "Tremblay Construction Inc.");
        updated.put("fiscalYearEndDay", 30);
        log.setOldValues(old);
        log.setNewValues(updated);

        Long id = repo.saveAndFlush(log).getId();
        em.clear();

        AuditLog reloaded = repo.findById(id).orElseThrow();
        assertThat(reloaded.getOldValues())
                .containsEntry("name", "Tremblay Const.")
                .containsEntry("fiscalYearEndDay", 31);
        assertThat(reloaded.getNewValues())
                .containsEntry("name", "Tremblay Construction Inc.")
                .containsEntry("fiscalYearEndDay", 30);
        assertThat(reloaded.getAction()).isEqualTo(AuditAction.CLIENT_UPDATED);
        assertThat(reloaded.getResourceType()).isEqualTo(AuditResourceType.CLIENT);
    }

    @Test
    void nullResourceIdAndNullMapsAreAllowed() {
        AuditLog log = entry();
        log.setResourceId(null);
        log.setClientId(null);

        Long id = repo.saveAndFlush(log).getId();
        em.clear();

        AuditLog reloaded = repo.findById(id).orElseThrow();
        assertThat(reloaded.getResourceId()).isNull();
        assertThat(reloaded.getOldValues()).isNull();
        assertThat(reloaded.getNewValues()).isNull();
    }

    @Test
    void performedAtIsSetOnPersist() {
        Instant before = Instant.now();
        AuditLog saved = repo.saveAndFlush(entry());
        assertThat(saved.getPerformedAt()).isNotNull();
        assertThat(saved.getPerformedAt()).isAfterOrEqualTo(before.minusSeconds(1));
    }
}
