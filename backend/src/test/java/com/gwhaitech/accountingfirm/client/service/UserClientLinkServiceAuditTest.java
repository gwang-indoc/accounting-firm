package com.gwhaitech.accountingfirm.client.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import com.gwhaitech.accountingfirm.auth.domain.User;
import com.gwhaitech.accountingfirm.client.domain.Client;
import com.gwhaitech.accountingfirm.client.domain.ClientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserClientLinkServiceAuditTest {

    @Mock private ClientRepository repo;
    @Mock private AuditService auditService;

    private UserClientLinkService service;

    @BeforeEach
    void setUp() {
        service = new UserClientLinkService(repo, auditService);
    }

    @Test
    void linkIfPossible_recordsLinkWithExplicitActor() {
        User user = new User();
        user.setId(7L);
        user.setEmail("pierre@example.com");
        Client client = new Client();
        client.setId(20L);
        client.setEmail("pierre@example.com");
        when(repo.findByUserId(7L)).thenReturn(Optional.empty());
        when(repo.findByEmailIgnoreCaseOrderById("pierre@example.com")).thenReturn(List.of(client));
        when(repo.save(client)).thenReturn(client);

        service.linkIfPossible(user);

        verify(auditService).record(eq(user), eq(AuditAction.USER_CLIENT_LINKED), eq(AuditResourceType.USER),
                eq(7L), eq(20L), eq("Auto-linked user pierre@example.com to client 20"), isNull(), isNull());
    }

    @Test
    void linkIfPossible_alreadyLinked_recordsNothing() {
        User user = new User();
        user.setId(7L);
        user.setEmail("pierre@example.com");
        Client existing = new Client();
        existing.setId(20L);
        existing.setUserId(7L);
        when(repo.findByUserId(7L)).thenReturn(Optional.of(existing));

        service.linkIfPossible(user);

        verifyNoInteractions(auditService);
    }
}
