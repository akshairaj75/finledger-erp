package com.backend.finledger.audit.service;

import com.backend.finledger.audit.entity.AuditAction;
import com.backend.finledger.audit.entity.AuditLog;
import com.backend.finledger.audit.repository.AuditLogRepository;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.security.UserPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Persists failed/blocked API actions (e.g. insufficient stock, closed period, access denied)
 * in an independent REQUIRES_NEW transaction so they survive business transaction rollbacks.
 */
@Service
public class AuditFailureService {

    private static final Logger log = LoggerFactory.getLogger(AuditFailureService.class);
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final Map<String, String> RESOURCE_TO_ENTITY = Map.ofEntries(
            Map.entry("quotations", "Quotation"),
            Map.entry("delivery-notes", "DeliveryNote"),
            Map.entry("invoices", "Invoice"),
            Map.entry("bills", "Bill"),
            Map.entry("receipts", "Receipt"),
            Map.entry("payments", "Payment"),
            Map.entry("expenses", "Expense"),
            Map.entry("journal-entries", "JournalEntry"),
            Map.entry("customers", "Customer"),
            Map.entry("vendors", "Vendor"),
            Map.entry("items", "Item"),
            Map.entry("stock-adjustments", "StockAdjustment"),
            Map.entry("stock-transfers", "StockTransfer"),
            Map.entry("leads", "Lead"),
            Map.entry("opportunities", "Opportunity"),
            Map.entry("accounts", "Account"),
            Map.entry("bank-reconciliations", "BankReconciliation"),
            Map.entry("users", "User"),
            Map.entry("roles", "Role"),
            Map.entry("companies", "Company"),
            Map.entry("zatca", "Zatca")
    );

    private final AuditLogRepository auditLogRepository;

    public AuditFailureService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logFailure(HttpServletRequest request, int httpStatus, String errorCode, String reason) {
        if (request == null) {
            return;
        }
        String method = request.getMethod() != null ? request.getMethod().toUpperCase() : "GET";
        if (!MUTATING_METHODS.contains(method) && httpStatus != 403) {
            return;
        }

        Optional<UserPrincipal> principalOpt = CurrentUser.getPrincipal();
        if (principalOpt.isEmpty() || principalOpt.get().getCompanyId() == null) {
            return;
        }

        UserPrincipal principal = principalOpt.get();
        String uri = request.getRequestURI();
        EntityRef ref = resolveEntityFromUri(uri);

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("method", method);
            payload.put("endpoint", uri);
            payload.put("status", httpStatus);
            payload.put("errorCode", errorCode != null ? errorCode : "ERROR");
            payload.put("reason", reason != null ? reason : "Request failed");

            String json = OBJECT_MAPPER.writeValueAsString(payload);
            String ip = resolveClientIp(request);

            AuditLog entry = new AuditLog(
                    principal.getCompanyId(),
                    principal.getId(),
                    ref.entityName(),
                    ref.entityId(),
                    AuditAction.FAILED,
                    null,
                    json,
                    ip
            );
            auditLogRepository.save(entry);
        } catch (Exception e) {
            log.warn("Failed to persist failure audit log for {} {}: {}", method, uri, e.getMessage());
        }
    }

    public record EntityRef(String entityName, Long entityId) {}

    public static EntityRef resolveEntityFromUri(String uri) {
        if (uri == null || uri.isBlank()) {
            return new EntityRef("System", 0L);
        }
        String cleaned = uri;
        if (cleaned.startsWith("/api/v1/")) {
            cleaned = cleaned.substring("/api/v1/".length());
        } else if (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        String[] parts = cleaned.split("/");
        if (parts.length == 0 || parts[0].isBlank()) {
            return new EntityRef("System", 0L);
        }
        String resource = parts[0].toLowerCase();
        String entityName = RESOURCE_TO_ENTITY.getOrDefault(resource, toPascalCase(resource));
        Long entityId = 0L;
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].matches("\\d+")) {
                try {
                    entityId = Long.parseLong(parts[i]);
                    break;
                } catch (NumberFormatException ignored) {
                    // keep 0L
                }
            }
        }
        return new EntityRef(entityName, entityId);
    }

    private static String toPascalCase(String kebab) {
        StringBuilder sb = new StringBuilder();
        for (String part : kebab.split("-")) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0)));
                if (part.length() > 1) {
                    sb.append(part.substring(1));
                }
            }
        }
        return sb.isEmpty() ? "System" : sb.toString();
    }

    private static String resolveClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
