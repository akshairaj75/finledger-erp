package com.backend.finledger;

import com.backend.finledger.currency.controller.CurrencyController;
import com.backend.finledger.inventory.controller.ItemController;
import com.backend.finledger.inventory.controller.WarehouseController;
import com.backend.finledger.ledger.controller.AccountController;
import com.backend.finledger.tax.controller.TaxRateController;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.expression.method.MethodSecurityExpressionOperations;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.util.MethodInvocationUtils;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RbacLookupAuthorizationTest {

    private final ExpressionParser parser = new SpelExpressionParser();
    private final DefaultMethodSecurityExpressionHandler handler = new DefaultMethodSecurityExpressionHandler();

    private boolean isAllowed(Class<?> controller, String methodName, Class<?>[] paramTypes, String... authorities) throws NoSuchMethodException {
        Method method = controller.getMethod(methodName, paramTypes);
        PreAuthorize pre = method.getAnnotation(PreAuthorize.class);
        Authentication auth = new TestingAuthenticationToken("staff", "N/A", authorities);
        var mi = MethodInvocationUtils.createFromClass(null, controller, methodName, paramTypes, new Object[paramTypes.length]);
        EvaluationContext ctx = handler.createEvaluationContext(auth, mi);
        Boolean result = parser.parseExpression(pre.value()).getValue(ctx, Boolean.class);
        return Boolean.TRUE.equals(result);
    }

    @Test
    void storekeeperCanReadAccountsTaxRatesWarehousesAndItems() throws Exception {
        String[] storekeeper = {"DASHBOARD_VIEW", "ITEM_VIEW", "ITEM_CREATE", "ITEM_EDIT", "STOCK_ADJUST", "STOCK_TRANSFER"};
        assertTrue(isAllowed(AccountController.class, "listAccounts",
                new Class<?>[]{com.backend.finledger.ledger.entity.AccountType.class, Boolean.class, String.class, Pageable.class}, storekeeper));
        assertTrue(isAllowed(TaxRateController.class, "listTaxRates", new Class<?>[]{}, storekeeper));
        assertTrue(isAllowed(WarehouseController.class, "listWarehouses", new Class<?>[]{}, storekeeper));
        assertTrue(isAllowed(ItemController.class, "getItem", new Class<?>[]{Long.class}, storekeeper));
    }

    @Test
    void accountantCanReadWarehousesItemsAndAccountsForReports() throws Exception {
        String[] accountant = {"REPORT_VIEW", "ACCOUNT_VIEW", "TAX_RATE_VIEW", "CURRENCY_VIEW"};
        assertTrue(isAllowed(WarehouseController.class, "listWarehouses", new Class<?>[]{}, accountant));
        assertTrue(isAllowed(ItemController.class, "listItems",
                new Class<?>[]{com.backend.finledger.inventory.entity.ItemType.class, Long.class, Boolean.class, String.class, Pageable.class}, accountant));
        assertTrue(isAllowed(AccountController.class, "listAccounts",
                new Class<?>[]{com.backend.finledger.ledger.entity.AccountType.class, Boolean.class, String.class, Pageable.class}, accountant));
    }

    @Test
    void arAndApClerksCanReadCurrenciesForReceiptsAndPayments() throws Exception {
        assertTrue(isAllowed(CurrencyController.class, "getAll", new Class<?>[]{}, "RECEIPT_CREATE"));
        assertTrue(isAllowed(CurrencyController.class, "getExchangeRates", new Class<?>[]{}, "PAYMENT_CREATE"));
    }

    @Test
    void employeeCannotAccessUnrelatedAdminOrAccountingLookups() throws Exception {
        String[] employee = {"DASHBOARD_VIEW", "EXPENSE_VIEW", "EXPENSE_CREATE"};
        assertFalse(isAllowed(AccountController.class, "listAccounts",
                new Class<?>[]{com.backend.finledger.ledger.entity.AccountType.class, Boolean.class, String.class, Pageable.class}, employee));
        assertFalse(isAllowed(WarehouseController.class, "listWarehouses", new Class<?>[]{}, employee));
        assertTrue(isAllowed(TaxRateController.class, "listTaxRates", new Class<?>[]{}, employee));
        assertTrue(isAllowed(CurrencyController.class, "getAll", new Class<?>[]{}, employee));
    }
}
