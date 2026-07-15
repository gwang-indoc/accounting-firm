package com.gwhaitech.accountingfirm.client.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import com.gwhaitech.accountingfirm.auth.domain.User;
import com.gwhaitech.accountingfirm.auth.domain.UserRepository;
import com.gwhaitech.accountingfirm.client.domain.BusinessType;
import com.gwhaitech.accountingfirm.client.domain.Client;
import com.gwhaitech.accountingfirm.client.domain.ClientEngagementRepository;
import com.gwhaitech.accountingfirm.client.domain.ClientRepository;
import com.gwhaitech.accountingfirm.client.dto.CreateClientRequest;
import com.gwhaitech.accountingfirm.client.dto.UpdateClientRequest;
import com.gwhaitech.accountingfirm.client.exception.ClientAccessDeniedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClientServiceAuditTest {

    @Mock private ClientRepository clientRepository;
    @Mock private UserRepository userRepository;
    @Mock private ClientEngagementRepository engagementRepository;
    @Mock private AuditService auditService;

    @InjectMocks
    private ClientService clientService;

    @Captor private ArgumentCaptor<Map<String, Object>> oldValuesCaptor;
    @Captor private ArgumentCaptor<Map<String, Object>> newValuesCaptor;

    private static final Long ADMIN_ID = 99L;

    private Client existingClient() {
        Client c = new Client();
        c.setId(5L);
        c.setName("Old Name");
        c.setEmail("old@example.com");
        c.setPhone("555-1111");
        c.setAdminId(ADMIN_ID);
        c.setBusinessType(BusinessType.PERSONAL);
        c.setFiscalYearEndMonth((short) 12);
        c.setFiscalYearEndDay((short) 31);
        return c;
    }

    @Test
    void createClient_recordsClientCreatedWithName() {
        when(userRepository.findByEmail("a@b.com")).thenReturn(Optional.of(new User()));
        when(clientRepository.findByEmailIgnoreCaseOrderById("a@b.com")).thenReturn(List.of());
        when(clientRepository.save(any(Client.class))).thenAnswer(inv -> {
            Client c = inv.getArgument(0);
            c.setId(5L);
            return c;
        });

        clientService.createClient(new CreateClientRequest("Acme", "a@b.com", null,
                BusinessType.PERSONAL, null, null), ADMIN_ID);

        verify(auditService).record(eq(AuditAction.CLIENT_CREATED), eq(AuditResourceType.CLIENT),
                eq(5L), eq(5L), eq("Client created: Acme"), isNull(), eq(Map.of("name", "Acme")));
    }

    @Test
    void updateClient_recordsDiffOfChangedFieldsOnly_oldValuesAreCapturedBeforeMutation() {
        Client client = existingClient();
        when(clientRepository.findById(5L)).thenReturn(Optional.of(client));
        when(clientRepository.save(any(Client.class))).thenAnswer(inv -> inv.getArgument(0));

        // name changes, phone stays the same
        clientService.updateClient(5L, new UpdateClientRequest("New Name", "old@example.com",
                "555-1111", BusinessType.PERSONAL, null, null), ADMIN_ID);

        verify(auditService).record(eq(AuditAction.CLIENT_UPDATED), eq(AuditResourceType.CLIENT),
                eq(5L), eq(5L), eq("Client updated"), oldValuesCaptor.capture(), newValuesCaptor.capture());

        // regression guard for snapshot aliasing: old must hold the PRE-mutation value
        assertThat(oldValuesCaptor.getValue()).containsEntry("name", "Old Name");
        assertThat(newValuesCaptor.getValue()).containsEntry("name", "New Name");
        assertThat(oldValuesCaptor.getValue()).doesNotContainKeys("phone", "email", "businessType");
        assertThat(newValuesCaptor.getValue()).doesNotContainKeys("phone", "email", "businessType");
    }

    @Test
    void deleteClient_recordsClientDeletedWithNameSnapshot() {
        when(clientRepository.findById(5L)).thenReturn(Optional.of(existingClient()));

        clientService.deleteClient(5L, ADMIN_ID);

        verify(auditService).record(eq(AuditAction.CLIENT_DELETED), eq(AuditResourceType.CLIENT),
                eq(5L), eq(5L), eq("Client deleted: Old Name"), eq(Map.of("name", "Old Name")), isNull());
    }

    @Test
    void updateClient_wrongAdmin_recordsAccessDeniedDetachedAndThrows() {
        when(clientRepository.findById(5L)).thenReturn(Optional.of(existingClient()));

        assertThatThrownBy(() -> clientService.updateClient(5L,
                new UpdateClientRequest("X", "old@example.com", null, BusinessType.PERSONAL, null, null), 12345L))
                .isInstanceOf(ClientAccessDeniedException.class);

        verify(auditService).recordDetached(eq(AuditAction.ACCESS_DENIED), eq(AuditResourceType.CLIENT),
                eq(5L), eq(5L), any(String.class), isNull(), isNull());
    }
}
