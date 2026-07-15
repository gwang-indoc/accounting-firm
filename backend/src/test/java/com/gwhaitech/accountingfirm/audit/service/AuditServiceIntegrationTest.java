package com.gwhaitech.accountingfirm.audit.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditLog;
import com.gwhaitech.accountingfirm.audit.domain.AuditLogRepository;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.auth.domain.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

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
@Import(AuditService.class)
class AuditServiceIntegrationTest {

    @Autowired
    AuditService auditService;

    @Autowired
    AuditLogRepository repo;

    @Autowired
    TestEntityManager em;

    @Autowired
    PlatformTransactionManager txManager;

    @BeforeEach
    void purgeCommittedResidue() {
        // recordDetached commits for real (REQUIRES_NEW) — purge in a committed
        // transaction so residue from earlier runs doesn't accumulate
        inNewTransaction(() -> repo.deleteAll());
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void inNewTransaction(Runnable work) {
        TransactionTemplate template = new TransactionTemplate(txManager,
                new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        template.executeWithoutResult(status -> work.run());
    }

    private User persistUser(String email, String role) {
        User user = new User();
        user.setEmail(email);
        user.setName("Test User");
        user.setRole(role);
        em.persistAndFlush(user);
        return user;
    }

    private void authenticateAs(User user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    void record_resolvesActorFromSecurityContext() {
        User admin = persistUser("jane@test.com", "ADMIN");
        authenticateAs(admin);

        auditService.record(AuditAction.CLIENT_CREATED, AuditResourceType.CLIENT,
                7L, 7L, "Client created: Acme", null, Map.of("name", "Acme"));

        List<AuditLog> rows = repo.findAll();
        assertThat(rows).hasSize(1);
        AuditLog row = rows.get(0);
        assertThat(row.getPerformedBy()).isEqualTo(admin.getId());
        assertThat(row.getActorRole()).isEqualTo("ADMIN");
        assertThat(row.getActorEmail()).isEqualTo("jane@test.com");
        assertThat(row.getAction()).isEqualTo(AuditAction.CLIENT_CREATED);
        assertThat(row.getResourceId()).isEqualTo(7L);
        assertThat(row.getClientId()).isEqualTo(7L);
        assertThat(row.getNewValues()).containsEntry("name", "Acme");
    }

    @Test
    void record_withoutAuthentication_fallsBackToSystemActor() {
        auditService.record(AuditAction.CLIENT_DELETED, AuditResourceType.CLIENT,
                3L, 3L, "cleanup", null, null);

        AuditLog row = repo.findAll().get(0);
        assertThat(row.getPerformedBy()).isNull();
        assertThat(row.getActorRole()).isEqualTo("SYSTEM");
        assertThat(row.getActorEmail()).isEqualTo("system");
    }

    @Test
    void record_withExplicitActor_usesGivenUser() {
        User user = persistUser("pierre@test.com", "USER");

        auditService.record(user, AuditAction.AUTH_LOGIN, AuditResourceType.USER,
                user.getId(), null, "Login", null, Map.of("method", "email_otp"));

        AuditLog row = repo.findAll().get(0);
        assertThat(row.getPerformedBy()).isEqualTo(user.getId());
        assertThat(row.getActorRole()).isEqualTo("USER");
        assertThat(row.getActorEmail()).isEqualTo("pierre@test.com");
        assertThat(row.getNewValues()).containsEntry("method", "email_otp");
    }

    @Test
    void recordUnauthenticated_writesUnknownActorWithoutUserRow() {
        auditService.recordUnauthenticated("m***@outlook.com", AuditAction.AUTH_LOGIN_FAILED,
                AuditResourceType.USER, "Email OTP failure", Map.of("method", "email_otp"));

        AuditLog row = repo.findAll().get(0);
        assertThat(row.getPerformedBy()).isNull();
        assertThat(row.getActorRole()).isEqualTo("UNKNOWN");
        assertThat(row.getActorEmail()).isEqualTo("m***@outlook.com");
        assertThat(row.getResourceId()).isNull();
    }

    @Test
    void recordDetached_commitsIndependentlyOfCallerTransaction() {
        // no authentication → SYSTEM actor (performed_by NULL, so no FK on the
        // uncommitted test-transaction data)
        auditService.recordDetached(AuditAction.ACCESS_DENIED, AuditResourceType.CLIENT,
                5L, 5L, "Access denied: caller 9 does not own client 5", null, null);

        // visible from a separate committed transaction — proves the REQUIRES_NEW commit
        long[] committedCount = new long[1];
        inNewTransaction(() -> committedCount[0] = repo.count());
        assertThat(committedCount[0]).isEqualTo(1);

        AuditLog row = repo.findAll().get(0);
        assertThat(row.getAction()).isEqualTo(AuditAction.ACCESS_DENIED);
        assertThat(row.getActorRole()).isEqualTo("SYSTEM");
    }
}
