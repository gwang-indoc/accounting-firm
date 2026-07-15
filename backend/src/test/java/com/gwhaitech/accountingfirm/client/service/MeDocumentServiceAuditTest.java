package com.gwhaitech.accountingfirm.client.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import com.gwhaitech.accountingfirm.auth.domain.User;
import com.gwhaitech.accountingfirm.client.domain.Client;
import com.gwhaitech.accountingfirm.client.domain.ClientDocument;
import com.gwhaitech.accountingfirm.client.domain.ClientDocumentRepository;
import com.gwhaitech.accountingfirm.client.domain.ClientRepository;
import com.gwhaitech.accountingfirm.storage.FileUploadValidator;
import com.gwhaitech.accountingfirm.storage.LocalStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MeDocumentServiceAuditTest {

    @TempDir
    Path tempDir;

    @Mock private ClientRepository clientRepo;
    @Mock private ClientDocumentRepository docRepo;
    @Mock private LocalStorageService storage;
    @Mock private FileUploadValidator fileUploadValidator;
    @Mock private AuditService auditService;

    @Captor private ArgumentCaptor<Map<String, Object>> newValuesCaptor;

    private MeDocumentService service;

    @BeforeEach
    void setUp() {
        service = new MeDocumentService(clientRepo, docRepo, storage, fileUploadValidator, auditService);
    }

    private User user(long id) {
        User u = new User();
        u.setId(id);
        return u;
    }

    private Client client(long id) {
        Client c = new Client();
        c.setId(id);
        return c;
    }

    private ClientDocument doc(long id, long clientId, String filename) {
        ClientDocument d = new ClientDocument();
        d.setId(id);
        d.setClientId(clientId);
        d.setYear((short) 2025);
        d.setFilename(filename);
        d.setFilePath("clients/" + clientId + "/2025/" + filename);
        return d;
    }

    @Test
    void getMyDocumentForDownload_recordsDownloadDetached() {
        when(clientRepo.findByUserId(7L)).thenReturn(Optional.of(client(20L)));
        when(docRepo.findById(8L)).thenReturn(Optional.of(doc(8L, 20L, "T4.pdf")));
        when(storage.resolve("clients/20/2025/T4.pdf")).thenReturn(tempDir.resolve("T4.pdf"));

        service.getMyDocumentForDownload(user(7L), 8L);

        verify(auditService).recordDetached(eq(AuditAction.DOCUMENT_DOWNLOADED), eq(AuditResourceType.DOCUMENT),
                eq(8L), eq(20L), eq("Downloaded: T4.pdf"), isNull(), isNull());
    }

    @Test
    void zipForYear_recordsOneBulkRowWithDocumentIds() throws Exception {
        Path fileA = Files.writeString(tempDir.resolve("a.pdf"), "a");
        Path fileB = Files.writeString(tempDir.resolve("b.pdf"), "b");
        when(clientRepo.findByUserId(7L)).thenReturn(Optional.of(client(20L)));
        ClientDocument docA = doc(8L, 20L, "a.pdf");
        ClientDocument docB = doc(9L, 20L, "b.pdf");
        when(docRepo.findByClientIdAndYearOrderByUploadedAtDesc(20L, 2025)).thenReturn(List.of(docA, docB));
        when(storage.resolve(docA.getFilePath())).thenReturn(fileA);
        when(storage.resolve(docB.getFilePath())).thenReturn(fileB);

        service.zipForYear(user(7L), 2025, new ByteArrayOutputStream());

        verify(auditService).recordDetached(eq(AuditAction.DOCUMENTS_BULK_DOWNLOADED),
                eq(AuditResourceType.DOCUMENT), isNull(), eq(20L),
                eq("ZIP download, year 2025, 2 documents"), isNull(), newValuesCaptor.capture());
        assertThat(newValuesCaptor.getValue())
                .containsEntry("year", 2025)
                .containsEntry("documentIds", List.of(8L, 9L));
    }
}
