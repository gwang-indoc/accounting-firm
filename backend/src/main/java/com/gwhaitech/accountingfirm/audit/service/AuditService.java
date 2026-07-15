package com.gwhaitech.accountingfirm.audit.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditLog;
import com.gwhaitech.accountingfirm.audit.domain.AuditLogRepository;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.auth.domain.User;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;
import java.util.Objects;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    /**
     * Joins the caller's transaction — the audit row is atomic with the business
     * change (commits and rolls back together). Opens its own transaction when the
     * caller has none. Do NOT wrap in try/catch: if the audit insert fails, the
     * business change must fail with it.
     */
    @Transactional
    public void record(AuditAction action, AuditResourceType resourceType,
                       Long resourceId, Long clientId, String description,
                       Map<String, Object> oldValues, Map<String, Object> newValues) {
        auditLogRepository.save(build(resolveActor(), action, resourceType,
                resourceId, clientId, description, oldValues, newValues));
    }

    /** Explicit-actor variant for auth flows where the SecurityContext is not yet populated. */
    @Transactional
    public void record(User actor, AuditAction action, AuditResourceType resourceType,
                       Long resourceId, Long clientId, String description,
                       Map<String, Object> oldValues, Map<String, Object> newValues) {
        auditLogRepository.save(build(new Actor(actor.getId(), actor.getRole(), actor.getEmail()),
                action, resourceType, resourceId, clientId, description, oldValues, newValues));
    }

    /**
     * Commits independently of the caller's transaction (REQUIRES_NEW). Needed when
     * the caller's transaction cannot carry the write: read-only transactions
     * (document downloads) and paths that are about to roll back (ACCESS_DENIED).
     * Never use for normal mutations — it would record actions that didn't happen.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDetached(AuditAction action, AuditResourceType resourceType,
                               Long resourceId, Long clientId, String description,
                               Map<String, Object> oldValues, Map<String, Object> newValues) {
        auditLogRepository.save(build(resolveActor(), action, resourceType,
                resourceId, clientId, description, oldValues, newValues));
    }

    /** Unauthenticated events (failed logins): no user row, role UNKNOWN, best-effort email hint. */
    @Transactional
    public void recordUnauthenticated(String emailHint, AuditAction action, AuditResourceType resourceType,
                                      String description, Map<String, Object> newValues) {
        Actor actor = new Actor(null, "UNKNOWN", emailHint != null && !emailHint.isBlank() ? emailHint : "unknown");
        auditLogRepository.save(build(actor, action, resourceType, null, null, description, null, newValues));
    }

    /** Adds the pair to the maps only when the value actually changed. */
    public static void diff(Map<String, Object> oldValues, Map<String, Object> newValues,
                            String field, Object oldValue, Object newValue) {
        if (!Objects.equals(oldValue, newValue)) {
            oldValues.put(field, oldValue);
            newValues.put(field, newValue);
        }
    }

    /** {@code jane@example.com} → {@code j***@example.com} — for failed-login rows. */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) return "unknown";
        int at = email.indexOf('@');
        if (at < 1) return "***";
        return email.charAt(0) + "***" + email.substring(at);
    }

    private AuditLog build(Actor actor, AuditAction action, AuditResourceType resourceType,
                           Long resourceId, Long clientId, String description,
                           Map<String, Object> oldValues, Map<String, Object> newValues) {
        AuditLog log = new AuditLog();
        log.setPerformedBy(actor.id());
        log.setActorRole(actor.role());
        log.setActorEmail(actor.email());
        log.setAction(action);
        log.setResourceType(resourceType);
        log.setResourceId(resourceId);
        log.setClientId(clientId);
        log.setDescription(description);
        log.setOldValues(oldValues != null && !oldValues.isEmpty() ? oldValues : null);
        log.setNewValues(newValues != null && !newValues.isEmpty() ? newValues : null);
        applyRequestContext(log);
        return log;
    }

    private Actor resolveActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User user) {
            return new Actor(user.getId(), user.getRole(), user.getEmail());
        }
        return new Actor(null, "SYSTEM", "system");
    }

    private void applyRequestContext(AuditLog log) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            HttpServletRequest request = servletAttrs.getRequest();
            // Direct connections today: getRemoteAddr() is correct. Behind a reverse proxy,
            // set server.forward-headers-strategy=framework — never parse X-Forwarded-For here.
            log.setIpAddress(request.getRemoteAddr());
            String userAgent = request.getHeader("User-Agent");
            if (userAgent != null && userAgent.length() > 512) {
                userAgent = userAgent.substring(0, 512);
            }
            log.setUserAgent(userAgent);
        }
    }

    private record Actor(Long id, String role, String email) {}
}
