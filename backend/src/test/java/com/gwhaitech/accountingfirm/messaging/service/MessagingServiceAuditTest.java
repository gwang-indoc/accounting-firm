package com.gwhaitech.accountingfirm.messaging.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import com.gwhaitech.accountingfirm.client.domain.Client;
import com.gwhaitech.accountingfirm.client.domain.ClientRepository;
import com.gwhaitech.accountingfirm.messaging.domain.Message;
import com.gwhaitech.accountingfirm.messaging.domain.MessageRepository;
import com.gwhaitech.accountingfirm.messaging.domain.MessageThread;
import com.gwhaitech.accountingfirm.messaging.domain.MessageThreadRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MessagingServiceAuditTest {

    @Mock private MessageThreadRepository threadRepo;
    @Mock private MessageRepository messageRepo;
    @Mock private ClientRepository clientRepo;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private AuditService auditService;

    private MessagingService service;

    @BeforeEach
    void setUp() {
        service = new MessagingService(threadRepo, messageRepo, clientRepo, eventPublisher, auditService);
    }

    @Test
    void createThreadAsAdmin_recordsThreadCreated() {
        Client client = new Client();
        client.setId(7L);
        when(clientRepo.findById(7L)).thenReturn(Optional.of(client));
        when(threadRepo.save(any())).thenAnswer(inv -> {
            MessageThread t = spy((MessageThread) inv.getArgument(0));
            doReturn(30L).when(t).getId();
            return t;
        });
        when(messageRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.createThreadAsAdmin(7L, "Missing T4 slip", "Please upload it", 99L);

        verify(auditService).record(eq(AuditAction.THREAD_CREATED), eq(AuditResourceType.MESSAGE_THREAD),
                eq(30L), eq(7L), eq("Thread created: Missing T4 slip"), isNull(), isNull());
    }

    @Test
    void postAdminReply_recordsMessagePosted() {
        MessageThread thread = new MessageThread();
        thread.setClientId(7L);
        thread.setSubject("Missing T4 slip");
        when(threadRepo.findById(30L)).thenReturn(Optional.of(thread));
        when(threadRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepo.save(any())).thenAnswer(inv -> {
            Message m = spy((Message) inv.getArgument(0));
            doReturn(101L).when(m).getId();
            return m;
        });

        service.postAdminReply(7L, 30L, "Any update?", 99L);

        verify(auditService).record(eq(AuditAction.MESSAGE_POSTED), eq(AuditResourceType.MESSAGE),
                eq(101L), eq(7L), eq("Message posted in thread: Missing T4 slip"), isNull(), isNull());
    }
}
