package com.gwhaitech.accountingfirm.audit.controller;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.dto.AuditLogDto;
import com.gwhaitech.accountingfirm.audit.dto.AuditPageDto;
import com.gwhaitech.accountingfirm.audit.dto.AuditSearchFilters;
import com.gwhaitech.accountingfirm.audit.service.AuditQueryService;
import com.gwhaitech.accountingfirm.auth.domain.UserRepository;
import com.gwhaitech.accountingfirm.auth.service.JwtService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuditController.class)
@Import(AuditControllerTest.TestSecurityConfig.class)
class AuditControllerTest {

    @TestConfiguration
    static class TestSecurityConfig {
        @Bean
        SecurityFilterChain testFilterChain(HttpSecurity http) throws Exception {
            http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
            return http.build();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AuditQueryService auditQueryService;

    private AuditPageDto samplePage() {
        AuditLogDto dto = new AuditLogDto(1042L, Instant.parse("2026-07-15T14:23:11Z"), 5L,
                "jane@gwhaccounting.com", "ADMIN", AuditAction.DOCUMENT_UPLOADED,
                AuditResourceType.DOCUMENT, 88L, 12L, "203.0.113.7", "Chrome",
                "Uploaded: T1-2025.pdf", null, Map.of("year", 2025));
        return new AuditPageDto(List.of(dto), 0, 50, 1204L);
    }

    @Test
    void search_returnsPageShapeFromSection6() throws Exception {
        when(auditQueryService.search(org.mockito.ArgumentMatchers.any(), anyInt(), anyInt()))
                .thenReturn(samplePage());

        mockMvc.perform(get("/api/admin/audit"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1042))
                .andExpect(jsonPath("$.content[0].actorEmail").value("jane@gwhaccounting.com"))
                .andExpect(jsonPath("$.content[0].action").value("DOCUMENT_UPLOADED"))
                .andExpect(jsonPath("$.content[0].ipAddress").value("203.0.113.7"))
                .andExpect(jsonPath("$.content[0].newValues.year").value(2025))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.totalElements").value(1204));
    }

    @Test
    void search_bindsAllFilterParams() throws Exception {
        when(auditQueryService.search(org.mockito.ArgumentMatchers.any(), anyInt(), anyInt()))
                .thenReturn(samplePage());

        mockMvc.perform(get("/api/admin/audit")
                        .param("action", "CLIENT_CREATED", "CLIENT_DELETED")
                        .param("resourceType", "CLIENT")
                        .param("performedBy", "5")
                        .param("clientId", "12")
                        .param("actorEmail", "jane")
                        .param("q", "tremblay")
                        .param("dateFrom", "2026-06-15T00:00:00Z")
                        .param("dateTo", "2026-07-15T23:59:59Z")
                        .param("page", "2")
                        .param("size", "25"))
                .andExpect(status().isOk());

        ArgumentCaptor<AuditSearchFilters> captor = ArgumentCaptor.forClass(AuditSearchFilters.class);
        verify(auditQueryService).search(captor.capture(), eq(2), eq(25));
        AuditSearchFilters f = captor.getValue();
        assertThat(f.actions()).containsExactly(AuditAction.CLIENT_CREATED, AuditAction.CLIENT_DELETED);
        assertThat(f.resourceType()).isEqualTo(AuditResourceType.CLIENT);
        assertThat(f.performedBy()).isEqualTo(5L);
        assertThat(f.clientId()).isEqualTo(12L);
        assertThat(f.actorEmail()).isEqualTo("jane");
        assertThat(f.q()).isEqualTo("tremblay");
        assertThat(f.dateFrom()).isEqualTo(Instant.parse("2026-06-15T00:00:00Z"));
        assertThat(f.dateTo()).isEqualTo(Instant.parse("2026-07-15T23:59:59Z"));
    }

    @Test
    void forClient_forcesClientIdFilter() throws Exception {
        when(auditQueryService.search(org.mockito.ArgumentMatchers.any(), anyInt(), anyInt()))
                .thenReturn(samplePage());

        mockMvc.perform(get("/api/admin/audit/clients/12"))
                .andExpect(status().isOk());

        ArgumentCaptor<AuditSearchFilters> captor = ArgumentCaptor.forClass(AuditSearchFilters.class);
        verify(auditQueryService).search(captor.capture(), eq(0), eq(50));
        assertThat(captor.getValue().clientId()).isEqualTo(12L);
    }

    @Test
    void forUser_forcesPerformedByFilter() throws Exception {
        when(auditQueryService.search(org.mockito.ArgumentMatchers.any(), anyInt(), anyInt()))
                .thenReturn(samplePage());

        mockMvc.perform(get("/api/admin/audit/users/5"))
                .andExpect(status().isOk());

        ArgumentCaptor<AuditSearchFilters> captor = ArgumentCaptor.forClass(AuditSearchFilters.class);
        verify(auditQueryService).search(captor.capture(), eq(0), eq(50));
        assertThat(captor.getValue().performedBy()).isEqualTo(5L);
    }
}
