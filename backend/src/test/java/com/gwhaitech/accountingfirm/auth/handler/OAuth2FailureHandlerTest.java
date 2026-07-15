package com.gwhaitech.accountingfirm.auth.handler;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class OAuth2FailureHandlerTest {

    @Test
    void failure_recordsAuthLoginFailedAndRedirectsToDefaultFailureUrl() throws Exception {
        AuditService auditService = mock(AuditService.class);
        OAuth2FailureHandler handler = new OAuth2FailureHandler(auditService);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.onAuthenticationFailure(request, response, new BadCredentialsException("invalid_grant"));

        verify(auditService).recordUnauthenticated(eq("unknown"), eq(AuditAction.AUTH_LOGIN_FAILED),
                eq(AuditResourceType.USER), contains("invalid_grant"), eq(Map.of("method", "google")));
        assertThat(response.getRedirectedUrl()).isEqualTo("/login?error");
    }
}
