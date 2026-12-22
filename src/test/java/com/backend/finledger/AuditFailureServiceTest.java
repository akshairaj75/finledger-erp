package com.backend.finledger;

import com.backend.finledger.audit.entity.AuditAction;
import com.backend.finledger.audit.entity.AuditLog;
import com.backend.finledger.audit.repository.AuditLogRepository;
import com.backend.finledger.audit.service.AuditFailureService;
import com.backend.finledger.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AuditFailureServiceTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void logsFailedMutatingRequestWithEntityIdAndReason() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        AuditFailureService service = new AuditFailureService(repo);

        UserPrincipal principal = new UserPrincipal(42L, 7L, "staff@test.com", "", "Staff User", true, Set.of("INVOICE_CREATE"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/delivery-notes/77/dispatch");
        req.setRemoteAddr("127.0.0.1");

        service.logFailure(req, 422, "INSUFFICIENT_STOCK", "Only 2 available in Warehouse Main");

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(repo).save(captor.capture());
        AuditLog saved = captor.getValue();

        assertEquals(7L, saved.getCompanyId());
        assertEquals(42L, saved.getUserId());
        assertEquals("DeliveryNote", saved.getEntityName());
        assertEquals(77L, saved.getEntityId());
        assertEquals(AuditAction.FAILED, saved.getAction());
        assertTrue(saved.getNewValues().contains("INSUFFICIENT_STOCK"));
        assertTrue(saved.getNewValues().contains("Only 2 available in Warehouse Main"));
    }

    @Test
    void skipsNonForbiddenGetRequests() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        AuditFailureService service = new AuditFailureService(repo);

        UserPrincipal principal = new UserPrincipal(42L, 7L, "staff@test.com", "", "Staff User", true, Set.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/invoices/99");
        service.logFailure(req, 404, "NOT_FOUND", "Not found");

        verify(repo, never()).save(org.mockito.ArgumentMatchers.any());
    }
}
