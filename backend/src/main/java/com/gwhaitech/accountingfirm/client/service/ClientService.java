package com.gwhaitech.accountingfirm.client.service;

import com.gwhaitech.accountingfirm.audit.domain.AuditAction;
import com.gwhaitech.accountingfirm.audit.domain.AuditResourceType;
import com.gwhaitech.accountingfirm.audit.service.AuditService;
import com.gwhaitech.accountingfirm.auth.domain.UserRepository;
import com.gwhaitech.accountingfirm.client.domain.BusinessType;
import com.gwhaitech.accountingfirm.client.domain.Client;
import com.gwhaitech.accountingfirm.client.domain.ClientEngagementRepository;
import com.gwhaitech.accountingfirm.client.domain.ClientRepository;
import com.gwhaitech.accountingfirm.client.domain.EngagementStatus;
import com.gwhaitech.accountingfirm.client.dto.ClientDto;
import com.gwhaitech.accountingfirm.client.dto.CreateClientRequest;
import com.gwhaitech.accountingfirm.client.dto.UpdateClientRequest;
import com.gwhaitech.accountingfirm.client.exception.ClientAccessDeniedException;
import com.gwhaitech.accountingfirm.client.exception.ClientEmailAlreadyExistsException;
import com.gwhaitech.accountingfirm.client.exception.ClientEmailNotRegisteredException;
import com.gwhaitech.accountingfirm.client.exception.ClientNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.MonthDay;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ClientService {

    private final ClientRepository clientRepository;
    private final UserRepository userRepository;
    private final ClientEngagementRepository engagementRepository;
    private final AuditService auditService;

    public ClientService(ClientRepository clientRepository, UserRepository userRepository,
                         ClientEngagementRepository engagementRepository, AuditService auditService) {
        this.clientRepository = clientRepository;
        this.userRepository = userRepository;
        this.engagementRepository = engagementRepository;
        this.auditService = auditService;
    }

    @Transactional
    public ClientDto createClient(CreateClientRequest request, Long adminId) {
        String email = request.email();
        if (userRepository.findByEmail(email).isEmpty()) {
            throw new ClientEmailNotRegisteredException(email);
        }
        if (!clientRepository.findByEmailIgnoreCaseOrderById(email).isEmpty()) {
            throw new ClientEmailAlreadyExistsException(email);
        }
        Client client = new Client();
        client.setName(request.name());
        client.setEmail(email);
        client.setPhone(request.phone());
        client.setAdminId(adminId);
        applyBusinessTypeAndFye(client, request.businessType(), request.fiscalYearEndMonth(), request.fiscalYearEndDay());
        Client saved = clientRepository.save(client);
        auditService.record(AuditAction.CLIENT_CREATED, AuditResourceType.CLIENT,
                saved.getId(), saved.getId(), "Client created: " + saved.getName(),
                null, Map.of("name", saved.getName()));
        return toDto(saved);
    }

    public List<ClientDto> findAll(Long adminId) {
        return clientRepository.findByAdminId(adminId).stream()
                .map(c -> toDto(c, activeEngagementStatus(c.getId())))
                .toList();
    }

    private EngagementStatus activeEngagementStatus(Long clientId) {
        return engagementRepository
                .findFirstByClientIdAndStatusNotOrderByTaxYearDesc(clientId, EngagementStatus.COMPLETED)
                .map(e -> e.getStatus())
                .orElseGet(() -> engagementRepository
                        .findFirstByClientIdOrderByTaxYearDesc(clientId)
                        .map(e -> e.getStatus())
                        .orElse(null));
    }

    public ClientDto findById(Long id, Long adminId) {
        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new ClientNotFoundException(id));
        if (!client.getAdminId().equals(adminId)) {
            auditAccessDenied(id);
            throw new ClientAccessDeniedException(id);
        }
        return toDto(client);
    }

    @Transactional
    public ClientDto updateClient(Long id, UpdateClientRequest request, Long adminId) {
        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new ClientNotFoundException(id));
        if (!client.getAdminId().equals(adminId)) {
            auditAccessDenied(id);
            throw new ClientAccessDeniedException(id);
        }
        // capture pre-mutation values — the managed entity shows new values after mutation
        String oldName = client.getName();
        String oldEmail = client.getEmail();
        String oldPhone = client.getPhone();
        BusinessType oldBusinessType = client.getBusinessType();
        Short oldFyeMonth = client.getFiscalYearEndMonth();
        Short oldFyeDay = client.getFiscalYearEndDay();

        client.setName(request.name());
        client.setEmail(request.email());
        client.setPhone(request.phone());
        applyBusinessTypeAndFye(client, request.businessType(), request.fiscalYearEndMonth(), request.fiscalYearEndDay());
        Client saved = clientRepository.save(client);

        Map<String, Object> oldValues = new LinkedHashMap<>();
        Map<String, Object> newValues = new LinkedHashMap<>();
        AuditService.diff(oldValues, newValues, "name", oldName, saved.getName());
        AuditService.diff(oldValues, newValues, "email", oldEmail, saved.getEmail());
        AuditService.diff(oldValues, newValues, "phone", oldPhone, saved.getPhone());
        AuditService.diff(oldValues, newValues, "businessType", oldBusinessType, saved.getBusinessType());
        AuditService.diff(oldValues, newValues, "fiscalYearEndMonth", oldFyeMonth, saved.getFiscalYearEndMonth());
        AuditService.diff(oldValues, newValues, "fiscalYearEndDay", oldFyeDay, saved.getFiscalYearEndDay());
        auditService.record(AuditAction.CLIENT_UPDATED, AuditResourceType.CLIENT,
                saved.getId(), saved.getId(), "Client updated", oldValues, newValues);
        return toDto(saved);
    }

    private void applyBusinessTypeAndFye(Client client, BusinessType businessType, Integer month, Integer day) {
        client.setBusinessType(businessType);
        if (businessType == BusinessType.PERSONAL) {
            client.setFiscalYearEndMonth((short) 12);
            client.setFiscalYearEndDay((short) 31);
        } else {
            if (month == null || day == null) {
                throw new IllegalArgumentException("fiscalYearEndMonth and fiscalYearEndDay are required for " + businessType);
            }
            try {
                MonthDay.of(month, day);
            } catch (DateTimeException e) {
                throw new IllegalArgumentException("Invalid fiscal year end date: month=" + month + ", day=" + day);
            }
            client.setFiscalYearEndMonth(month.shortValue());
            client.setFiscalYearEndDay(day.shortValue());
        }
    }

    @Transactional
    public void deleteClient(Long id, Long adminId) {
        Client client = clientRepository.findById(id)
                .orElseThrow(() -> new ClientNotFoundException(id));
        if (!client.getAdminId().equals(adminId)) {
            auditAccessDenied(id);
            throw new ClientAccessDeniedException(id);
        }
        clientRepository.delete(client);
        auditService.record(AuditAction.CLIENT_DELETED, AuditResourceType.CLIENT,
                id, id, "Client deleted: " + client.getName(),
                Map.of("name", client.getName()), null);
    }

    // REQUIRES_NEW: the exception about to be thrown rolls the caller back —
    // a same-transaction audit row would vanish with it
    private void auditAccessDenied(Long clientId) {
        auditService.recordDetached(AuditAction.ACCESS_DENIED, AuditResourceType.CLIENT,
                clientId, clientId, "Access denied: caller does not own client " + clientId, null, null);
    }

    private ClientDto toDto(Client c) {
        return toDto(c, null);
    }

    private ClientDto toDto(Client c, EngagementStatus activeEngagementStatus) {
        return new ClientDto(c.getId(), c.getName(), c.getEmail(), c.getPhone(), c.getCreatedAt(),
                c.getUserId(), c.getAdminId(), c.getBusinessType(),
                c.getFiscalYearEndMonth() != null ? c.getFiscalYearEndMonth().intValue() : null,
                c.getFiscalYearEndDay() != null ? c.getFiscalYearEndDay().intValue() : null,
                activeEngagementStatus);
    }
}
