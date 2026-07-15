package com.gwhaitech.accountingfirm.audit.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditLog;
import com.gwhaitech.accountingfirm.audit.domain.AuditLogRepository;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.dto.AuditPageDto;
import com.gwhaitech.accountingfirm.audit.dto.AuditSearchFilters;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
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
@Import(AuditQueryService.class)
class AuditQueryServiceIntegrationTest {

    @Autowired
    AuditQueryService service;

    @Autowired
    AuditLogRepository repo;

    @BeforeEach
    void cleanup() {
        repo.deleteAll();
    }

    private AuditLog seed(AuditAction action, Long clientId, String actorEmail, String description) {
        AuditLog log = new AuditLog();
        log.setActorRole("ADMIN");
        log.setActorEmail(actorEmail);
        log.setAction(action);
        log.setResourceType(action == AuditAction.DOCUMENT_UPLOADED
                ? AuditResourceType.DOCUMENT : AuditResourceType.CLIENT);
        log.setResourceId(1L);
        log.setClientId(clientId);
        log.setDescription(description);
        return repo.saveAndFlush(log);
    }

    @Test
    void noFilters_returnsAllNewestFirst() {
        seed(AuditAction.CLIENT_CREATED, 1L, "a@x.com", "first");
        seed(AuditAction.CLIENT_UPDATED, 1L, "a@x.com", "second");

        AuditPageDto page = service.search(emptyFilters(), 0, 50);

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.content()).hasSize(2);
        // same-instant ties broken by id DESC → latest insert first
        assertThat(page.content().get(0).description()).isEqualTo("second");
    }

    @Test
    void filtersByActionList() {
        seed(AuditAction.CLIENT_CREATED, 1L, "a@x.com", "create");
        seed(AuditAction.DOCUMENT_UPLOADED, 1L, "a@x.com", "upload");
        seed(AuditAction.CLIENT_DELETED, 1L, "a@x.com", "delete");

        AuditPageDto page = service.search(new AuditSearchFilters(
                List.of(AuditAction.CLIENT_CREATED, AuditAction.CLIENT_DELETED),
                null, null, null, null, null, null, null), 0, 50);

        assertThat(page.content()).hasSize(2);
        assertThat(page.content()).allSatisfy(dto ->
                assertThat(dto.action()).isIn(AuditAction.CLIENT_CREATED, AuditAction.CLIENT_DELETED));
    }

    @Test
    void filtersByClientId() {
        seed(AuditAction.CLIENT_UPDATED, 7L, "a@x.com", "seven");
        seed(AuditAction.CLIENT_UPDATED, 8L, "a@x.com", "eight");

        AuditPageDto page = service.search(new AuditSearchFilters(
                null, null, null, 7L, null, null, null, null), 0, 50);

        assertThat(page.content()).hasSize(1);
        assertThat(page.content().get(0).description()).isEqualTo("seven");
    }

    @Test
    void filtersByActorEmailContainsAndDescriptionContains_caseInsensitive() {
        seed(AuditAction.CLIENT_UPDATED, 1L, "Jane@Firm.com", "Updated Tremblay Construction");
        seed(AuditAction.CLIENT_UPDATED, 1L, "pierre@client.com", "Updated Boulangerie");

        AuditPageDto byActor = service.search(new AuditSearchFilters(
                null, null, null, null, "jane@", null, null, null), 0, 50);
        assertThat(byActor.content()).hasSize(1);
        assertThat(byActor.content().get(0).actorEmail()).isEqualTo("Jane@Firm.com");

        AuditPageDto byText = service.search(new AuditSearchFilters(
                null, null, null, null, null, "tremblay", null, null), 0, 50);
        assertThat(byText.content()).hasSize(1);
        assertThat(byText.content().get(0).description()).contains("Tremblay");
    }

    @Test
    void filtersByDateRange() {
        seed(AuditAction.CLIENT_CREATED, 1L, "a@x.com", "recent");
        Instant now = Instant.now();

        AuditPageDto inRange = service.search(new AuditSearchFilters(
                null, null, null, null, null, null,
                now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.HOURS)), 0, 50);
        assertThat(inRange.content()).hasSize(1);

        AuditPageDto outOfRange = service.search(new AuditSearchFilters(
                null, null, null, null, null, null,
                now.plus(1, ChronoUnit.HOURS), null), 0, 50);
        assertThat(outOfRange.content()).isEmpty();
    }

    @Test
    void paginates() {
        for (int i = 0; i < 5; i++) {
            seed(AuditAction.CLIENT_UPDATED, 1L, "a@x.com", "row " + i);
        }

        AuditPageDto page = service.search(emptyFilters(), 1, 2);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(2);
        assertThat(page.totalElements()).isEqualTo(5);
        assertThat(page.content()).hasSize(2);
    }

    @Test
    void dtoCarriesDiffMaps() {
        AuditLog log = new AuditLog();
        log.setActorRole("ADMIN");
        log.setActorEmail("a@x.com");
        log.setAction(AuditAction.CLIENT_UPDATED);
        log.setResourceType(AuditResourceType.CLIENT);
        log.setClientId(1L);
        log.setOldValues(Map.of("name", "Old"));
        log.setNewValues(Map.of("name", "New"));
        repo.saveAndFlush(log);

        AuditPageDto page = service.search(emptyFilters(), 0, 50);

        assertThat(page.content().get(0).oldValues()).containsEntry("name", "Old");
        assertThat(page.content().get(0).newValues()).containsEntry("name", "New");
    }

    private AuditSearchFilters emptyFilters() {
        return new AuditSearchFilters(null, null, null, null, null, null, null, null);
    }
}
