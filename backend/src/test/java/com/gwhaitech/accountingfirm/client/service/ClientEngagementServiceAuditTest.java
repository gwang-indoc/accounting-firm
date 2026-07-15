package com.gwhaitech.accountingfirm.client.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import com.gwhaitech.accountingfirm.auth.domain.UserRepository;
import com.gwhaitech.accountingfirm.client.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClientEngagementServiceAuditTest {

    @Mock private ClientEngagementRepository engagementRepository;
    @Mock private ClientEngagementHistoryRepository historyRepository;
    @Mock private ClientRepository clientRepository;
    @Mock private UserRepository userRepository;
    @Mock private JavaMailSender mailSender;
    @Mock private AuditService auditService;

    @Captor private ArgumentCaptor<Map<String, Object>> oldValuesCaptor;
    @Captor private ArgumentCaptor<Map<String, Object>> newValuesCaptor;

    private ClientEngagementService service;

    private static final Long CLIENT_ID = 10L;
    private static final Long ADMIN_ID = 99L;

    @BeforeEach
    void setUp() {
        service = new ClientEngagementService(engagementRepository, historyRepository,
                clientRepository, userRepository, mailSender, auditService);
        Client client = new Client();
        client.setId(CLIENT_ID);
        client.setAdminId(ADMIN_ID);
        when(clientRepository.findById(CLIENT_ID)).thenReturn(Optional.of(client));
    }

    @Test
    void createEngagement_recordsEngagementCreated() {
        when(engagementRepository.save(any())).thenAnswer(inv -> {
            ClientEngagement e = inv.getArgument(0);
            e.setId(3L);
            return e;
        });
        when(historyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.createEngagement(CLIENT_ID, 2025, "T1 2025", ADMIN_ID);

        verify(auditService).record(eq(AuditAction.ENGAGEMENT_CREATED), eq(AuditResourceType.ENGAGEMENT),
                eq(3L), eq(CLIENT_ID), eq("Engagement created: T1 2025"),
                isNull(), newValuesCaptor.capture());
        assertThat(newValuesCaptor.getValue())
                .containsEntry("taxYear", 2025)
                .containsEntry("name", "T1 2025");
    }

    @Test
    void transitionStatus_recordsStatusChangeWithOldAndNewValues() {
        ClientEngagement engagement = new ClientEngagement();
        engagement.setId(3L);
        engagement.setClientId(CLIENT_ID);
        engagement.setTaxYear((short) 2025);
        engagement.setStatus(EngagementStatus.START);
        when(engagementRepository.findById(3L)).thenReturn(Optional.of(engagement));
        when(engagementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(historyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.transitionStatus(CLIENT_ID, 3L, EngagementStatus.IN_PROCESSING, "docs received", ADMIN_ID);

        verify(auditService).record(eq(AuditAction.ENGAGEMENT_STATUS_CHANGED), eq(AuditResourceType.ENGAGEMENT),
                eq(3L), eq(CLIENT_ID), eq("Status: START → IN_PROCESSING"),
                oldValuesCaptor.capture(), newValuesCaptor.capture());
        assertThat(oldValuesCaptor.getValue()).containsEntry("status", "START");
        assertThat(newValuesCaptor.getValue())
                .containsEntry("status", "IN_PROCESSING")
                .containsEntry("note", "docs received");
    }
}
