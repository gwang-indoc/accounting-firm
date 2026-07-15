package com.gwhaitech.accountingfirm.auth.handler;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

@Component
public class OAuth2FailureHandler extends SimpleUrlAuthenticationFailureHandler {

    private final AuditService auditService;

    public OAuth2FailureHandler(AuditService auditService) {
        this.auditService = auditService;
        // same target Spring Security redirects to when no failure handler is registered
        setDefaultFailureUrl("/login?error");
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request,
                                        HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        // no authenticated User exists at failure time — performed_by NULL, role UNKNOWN by design
        auditService.recordUnauthenticated("unknown", AuditAction.AUTH_LOGIN_FAILED,
                AuditResourceType.USER, "OAuth2 login failure: " + exception.getMessage(),
                Map.of("method", "google"));
        super.onAuthenticationFailure(request, response, exception);
    }
}
