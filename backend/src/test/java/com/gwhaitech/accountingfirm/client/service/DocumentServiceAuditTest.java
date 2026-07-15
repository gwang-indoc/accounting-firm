package com.gwhaitech.accountingfirm.client.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import com.gwhaitech.accountingfirm.client.domain.ClientDocument;
import com.gwhaitech.accountingfirm.client.domain.ClientDocumentRepository;
import com.gwhaitech.accountingfirm.client.domain.ClientRepository;
import com.gwhaitech.accountingfirm.storage.FileUploadValidator;
import com.gwhaitech.accountingfirm.storage.LocalStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentServiceAuditTest {

    @Mock private LocalStorageService localStorageService;
    @Mock private ClientDocumentRepository clientDocumentRepository;
    @Mock private ClientRepository clientRepository;
    @Mock private FileUploadValidator fileUploadValidator;
    @Mock private AuditService auditService;

    @InjectMocks
    private DocumentService documentService;

    private ClientDocument doc(long id) {
        ClientDocument d = new ClientDocument();
        d.setId(id);
        d.setClientId(1L);
        d.setYear((short) 2025);
        d.setFilename("T1-2025.pdf");
        d.setFilePath("clients/1/2025/T1-2025.pdf");
        return d;
    }

    @Test
    void upload_recordsDocumentUploadedWithSize() {
        when(clientRepository.existsById(1L)).thenReturn(true);
        when(clientDocumentRepository.findByClientIdAndYearAndFilename(1L, 2025, "T1-2025.pdf"))
                .thenReturn(Optional.empty());
        when(clientDocumentRepository.save(any())).thenAnswer(inv -> {
            ClientDocument d = inv.getArgument(0);
            d.setId(8L);
            return d;
        });
        MockMultipartFile file = new MockMultipartFile("file", "T1-2025.pdf",
                "application/pdf", "%PDF-1.4".getBytes(StandardCharsets.US_ASCII));

        documentService.upload(1L, 2025, file, 99L);

        verify(auditService).record(eq(AuditAction.DOCUMENT_UPLOADED), eq(AuditResourceType.DOCUMENT),
                eq(8L), eq(1L), eq("Uploaded: T1-2025.pdf (8 bytes)"), isNull(), isNull());
    }

    @Test
    void deleteDocument_recordsDocumentDeleted() {
        when(clientDocumentRepository.findById(8L)).thenReturn(Optional.of(doc(8L)));

        documentService.deleteDocument(8L);

        verify(auditService).record(eq(AuditAction.DOCUMENT_DELETED), eq(AuditResourceType.DOCUMENT),
                eq(8L), eq(1L), eq("Deleted: T1-2025.pdf"), isNull(), isNull());
    }

    @Test
    void getDocumentForDownload_recordsDownloadDetached() {
        when(clientDocumentRepository.findById(8L)).thenReturn(Optional.of(doc(8L)));
        when(localStorageService.resolve("clients/1/2025/T1-2025.pdf")).thenReturn(Path.of("/tmp/x.pdf"));

        documentService.getDocumentForDownload(8L);

        // detached: the caller's transaction is read-only, a joined write would not flush
        verify(auditService).recordDetached(eq(AuditAction.DOCUMENT_DOWNLOADED), eq(AuditResourceType.DOCUMENT),
                eq(8L), eq(1L), eq("Downloaded: T1-2025.pdf"), isNull(), isNull());
    }
}
