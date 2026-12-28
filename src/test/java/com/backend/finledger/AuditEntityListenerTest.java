package com.backend.finledger;

import com.backend.finledger.audit.AuditEntityListener;
import com.backend.finledger.audit.entity.AuditAction;
import com.backend.finledger.inventory.entity.StockBalance;
import com.backend.finledger.inventory.entity.StockMovement;
import com.backend.finledger.sales.entity.DeliveryNote;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceLine;
import com.backend.finledger.security.JwtAuthFilter;
import com.backend.finledger.security.JwtService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class AuditEntityListenerTest {

    @Test
    void excludesChildLinesAndInternalStockEntities() throws Exception {
        Method isExcluded = AuditEntityListener.class.getDeclaredMethod("isExcluded", Object.class);
        isExcluded.setAccessible(true);

        assertTrue((boolean) isExcluded.invoke(null, new InvoiceLine()));
        assertTrue((boolean) isExcluded.invoke(null, new StockMovement()));
        assertTrue((boolean) isExcluded.invoke(null, new StockBalance()));

        assertFalse((boolean) isExcluded.invoke(null, new Invoice()));
        assertFalse((boolean) isExcluded.invoke(null, new DeliveryNote()));
    }

    @Test
    void detectsWorkflowActionsFromStatusTransitions() throws Exception {
        AuditEntityListener listener = new AuditEntityListener();
        Method detect = AuditEntityListener.class.getDeclaredMethod("detectActionFromState", Map.class, Map.class);
        detect.setAccessible(true);

        assertEquals(AuditAction.POST, detect.invoke(listener, Map.of("status", "DRAFT"), Map.of("status", "DISPATCHED")));
        assertEquals(AuditAction.POST, detect.invoke(listener, Map.of("status", "DRAFT"), Map.of("status", "SENT")));
        assertEquals(AuditAction.APPROVE, detect.invoke(listener, Map.of("status", "SENT"), Map.of("status", "ACCEPTED")));
        assertEquals(AuditAction.CONVERT, detect.invoke(listener, Map.of("status", "DISPATCHED"), Map.of("status", "INVOICED")));
    }

    @AfterEach
    void cleanupThreadLocals() {
        AuditEntityListener.clear();
    }

    @Test
    @SuppressWarnings("unchecked")
    void clearsThreadLocalsAfterGetRequestAndExceptionInFilter() throws Exception {
        Field cacheField = AuditEntityListener.class.getDeclaredField("PRE_IMAGE_CACHE");
        cacheField.setAccessible(true);
        ThreadLocal<Map<Object, String>> preImageCache = (ThreadLocal<Map<Object, String>>) cacheField.get(null);

        Field actionField = AuditEntityListener.class.getDeclaredField("ACTION_OVERRIDE");
        actionField.setAccessible(true);
        ThreadLocal<AuditAction> actionOverride = (ThreadLocal<AuditAction>) actionField.get(null);

        AuditEntityListener listener = new AuditEntityListener();
        JwtAuthFilter filter = new JwtAuthFilter(mock(JwtService.class));

        // 1. Read-only GET request path: @PostLoad populates cache, filter finally clears it
        MockHttpServletRequest getRequest = new MockHttpServletRequest("GET", "/api/invoices");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain readOnlyChain = (req, res) -> {
            listener.onPostLoad(new Invoice());
            assertFalse(preImageCache.get().isEmpty());
        };
        filter.doFilter(getRequest, response, readOnlyChain);
        assertTrue(preImageCache.get().isEmpty());
        assertNull(actionOverride.get());

        // 2. Exception path: @PostLoad + setActionOverride, exception thrown, filter finally still clears both
        FilterChain failingChain = (req, res) -> {
            AuditEntityListener.setActionOverride(AuditAction.POST);
            listener.onPostLoad(new Invoice());
            throw new RuntimeException("Simulated failure");
        };
        assertThrows(RuntimeException.class, () -> filter.doFilter(getRequest, response, failingChain));
        assertTrue(preImageCache.get().isEmpty());
        assertNull(actionOverride.get());
    }
}
