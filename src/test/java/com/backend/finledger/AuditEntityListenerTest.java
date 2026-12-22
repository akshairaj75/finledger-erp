package com.backend.finledger;

import com.backend.finledger.audit.AuditEntityListener;
import com.backend.finledger.audit.entity.AuditAction;
import com.backend.finledger.inventory.entity.StockBalance;
import com.backend.finledger.inventory.entity.StockMovement;
import com.backend.finledger.sales.entity.DeliveryNote;
import com.backend.finledger.sales.entity.Invoice;
import com.backend.finledger.sales.entity.InvoiceLine;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
}
