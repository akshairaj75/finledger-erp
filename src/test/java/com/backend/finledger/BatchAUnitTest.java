package com.backend.finledger;

import com.backend.finledger.attachment.service.impl.LocalFileStorageService;
import com.backend.finledger.audit.AuditEntityListener;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.ForbiddenException;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.repository.CrmPipelineStageRepository;
import com.backend.finledger.crm.repository.OpportunityRepository;
import com.backend.finledger.expense.repository.ExpenseCategoryRepository;
import com.backend.finledger.expense.repository.ExpenseRepository;
import com.backend.finledger.inventory.entity.Item;
import com.backend.finledger.inventory.entity.MovementType;
import com.backend.finledger.inventory.entity.StockSourceType;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.ItemCategoryRepository;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.StockBalanceRepository;
import com.backend.finledger.inventory.repository.StockMovementRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.CostingService;
import com.backend.finledger.inventory.service.impl.StockServiceImpl;
import com.backend.finledger.ledger.dto.CreateJournalEntryRequest;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.JournalLineRequest;
import com.backend.finledger.ledger.entity.*;
import com.backend.finledger.ledger.mapper.LedgerMapper;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.repository.CostCenterRepository;
import com.backend.finledger.ledger.repository.FiscalPeriodRepository;
import com.backend.finledger.ledger.repository.JournalEntryRepository;
import com.backend.finledger.ledger.repository.JournalLineRepository;
import com.backend.finledger.ledger.service.impl.PostingServiceImpl;
import com.backend.finledger.purchases.repository.BillRepository;
import com.backend.finledger.purchases.service.ApAgeingService;
import com.backend.finledger.report.dto.DashboardSummaryDto;
import com.backend.finledger.report.service.impl.ReportServiceImpl;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.ArAgeingService;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.user.entity.User;
import com.backend.finledger.user.entity.UserStatus;
import com.backend.finledger.banking.repository.BankAccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.mock.web.MockMultipartFile;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BatchAUnitTest {

    private MockedStatic<CurrentUser> currentUserMock;

    @BeforeEach
    void setUp() {
        currentUserMock = Mockito.mockStatic(CurrentUser.class);
        currentUserMock.when(CurrentUser::getCompanyId).thenReturn(1L);
        currentUserMock.when(CurrentUser::getUserId).thenReturn(10L);
    }

    @AfterEach
    void tearDown() {
        currentUserMock.close();
    }

    @Test
    @DisplayName("1. Reversal keeps original POSTED (netting to 0.00) and blocks double-reversal")
    void testReversalKeepsOriginalPostedAndBlocksDuplicate() {
        JournalEntryRepository jeRepo = mock(JournalEntryRepository.class);
        JournalLineRepository jlRepo = mock(JournalLineRepository.class);
        AccountRepository accRepo = mock(AccountRepository.class);
        CostCenterRepository ccRepo = mock(CostCenterRepository.class);
        FiscalPeriodRepository fpRepo = mock(FiscalPeriodRepository.class);
        CompanyRepository compRepo = mock(CompanyRepository.class);
        NumberSeriesService nsService = mock(NumberSeriesService.class);
        LedgerMapper mapper = mock(LedgerMapper.class);

        PostingServiceImpl postingService = new PostingServiceImpl(
                jeRepo, jlRepo, accRepo, fpRepo, ccRepo, compRepo, nsService, mapper);

        JournalEntry orig = new JournalEntry();
        orig.setId(100L);
        orig.setCompanyId(1L);
        orig.setEntryNo("JV-2026-0001");
        orig.setEntryDate(LocalDate.now());
        orig.setFiscalPeriodId(5L);
        orig.setStatus(JournalStatus.POSTED);
        orig.setTotalDebit(new BigDecimal("1000.00"));
        orig.setTotalCredit(new BigDecimal("1000.00"));

        JournalLine l1 = new JournalLine();
        l1.setAccountId(11L);
        l1.setDebit(new BigDecimal("1000.00"));
        l1.setCredit(BigDecimal.ZERO);
        l1.setBaseDebit(new BigDecimal("1000.00"));
        l1.setBaseCredit(BigDecimal.ZERO);
        orig.addLine(l1);

        JournalLine l2 = new JournalLine();
        l2.setAccountId(22L);
        l2.setDebit(BigDecimal.ZERO);
        l2.setCredit(new BigDecimal("1000.00"));
        l2.setBaseDebit(BigDecimal.ZERO);
        l2.setBaseCredit(new BigDecimal("1000.00"));
        orig.addLine(l2);

        FiscalPeriod openPeriod = new FiscalPeriod();
        openPeriod.setId(5L);
        openPeriod.setStatus(FiscalPeriodStatus.OPEN);

        when(jeRepo.findByCompanyIdAndId(1L, 100L)).thenReturn(Optional.of(orig));
        when(jeRepo.existsByCompanyIdAndReversalOfId(1L, 100L)).thenReturn(false).thenReturn(true);
        when(fpRepo.findPeriodByDate(eq(1L), any())).thenReturn(Optional.of(openPeriod));
        when(nsService.generateNextNumber(1L, DocType.JOURNAL)).thenReturn("JV-2026-0002");
        when(jeRepo.save(any(JournalEntry.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toEntryDto(any())).thenReturn(mock(JournalEntryDto.class));

        postingService.reverseJournalEntry(100L, "Void test");

        // Original must remain POSTED so original + reversal net to 0.00
        assertEquals(JournalStatus.POSTED, orig.getStatus());
        // Saved only once (the reversal entry), original is NOT overwritten to VOID
        verify(jeRepo, times(1)).save(any(JournalEntry.class));

        // Second reversal must be blocked
        BusinessException dup = assertThrows(BusinessException.class,
                () -> postingService.reverseJournalEntry(100L, "Duplicate"));
        assertEquals("DUPLICATE_REVERSAL", dup.getCode());
    }

    @Test
    @DisplayName("2. Foreign-currency posting absorbs per-line rounding drift (0.01-0.02) and balances")
    void testForeignCurrencyPerLineRoundingAbsorbed() {
        JournalEntryRepository jeRepo = mock(JournalEntryRepository.class);
        JournalLineRepository jlRepo = mock(JournalLineRepository.class);
        AccountRepository accRepo = mock(AccountRepository.class);
        CostCenterRepository ccRepo = mock(CostCenterRepository.class);
        FiscalPeriodRepository fpRepo = mock(FiscalPeriodRepository.class);
        CompanyRepository compRepo = mock(CompanyRepository.class);
        NumberSeriesService nsService = mock(NumberSeriesService.class);
        LedgerMapper mapper = mock(LedgerMapper.class);

        PostingServiceImpl postingService = new PostingServiceImpl(
                jeRepo, jlRepo, accRepo, fpRepo, ccRepo, compRepo, nsService, mapper);

        Company comp = new Company();
        comp.setId(1L);
        comp.setBaseCurrency("AED");
        when(compRepo.findById(1L)).thenReturn(Optional.of(comp));

        FiscalPeriod openPeriod = new FiscalPeriod();
        openPeriod.setId(5L);
        openPeriod.setStatus(FiscalPeriodStatus.OPEN);
        when(fpRepo.findPeriodByDate(eq(1L), any())).thenReturn(Optional.of(openPeriod));

        Account arAcc = new Account();
        arAcc.setId(1L);
        arAcc.setCode("1200");
        arAcc.setIsActive(true);
        arAcc.setIsGroup(false);
        Account revAcc = new Account();
        revAcc.setId(2L);
        revAcc.setCode("4000");
        revAcc.setIsActive(true);
        revAcc.setIsGroup(false);
        Account vatAcc = new Account();
        vatAcc.setId(3L);
        vatAcc.setCode("2200");
        vatAcc.setIsActive(true);
        vatAcc.setIsGroup(false);

        when(accRepo.findByCompanyIdAndId(1L, 1L)).thenReturn(Optional.of(arAcc));
        when(accRepo.findByCompanyIdAndId(1L, 2L)).thenReturn(Optional.of(revAcc));
        when(accRepo.findByCompanyIdAndId(1L, 3L)).thenReturn(Optional.of(vatAcc));
        when(nsService.generateNextNumber(1L, DocType.JOURNAL)).thenReturn("JV-2026-0010");
        when(jeRepo.save(any(JournalEntry.class))).thenAnswer(inv -> {
            JournalEntry saved = inv.getArgument(0);
            BigDecimal bd = saved.getLines().stream().map(JournalLine::getBaseDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal bc = saved.getLines().stream().map(JournalLine::getBaseCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertEquals(0, bd.compareTo(bc), "Base debits must strictly equal base credits after rounding adjustment");
            return saved;
        });
        when(mapper.toEntryDto(any())).thenReturn(mock(JournalEntryDto.class));

        // USD 10.50 @ 3.6725:
        // Debit AR: 10.50 * 3.6725 = 38.56125 -> 38.56
        // Credit Rev: 10.00 * 3.6725 = 36.725 -> 36.73
        // Credit VAT: 0.50 * 3.6725 = 1.83625 -> 1.84
        // Sum credits = 36.73 + 1.84 = 38.57 vs Debit 38.56 (0.01 drift!)
        CreateJournalEntryRequest req = new CreateJournalEntryRequest(
                LocalDate.of(2026, 5, 1),
                "INV-FX-001",
                "FX Rounding Test",
                JournalSourceType.INVOICE,
                10L,
                "USD",
                new BigDecimal("3.6725"),
                List.of(
                        new JournalLineRequest(1L, null, "AR", new BigDecimal("10.50"), BigDecimal.ZERO, null, null),
                        new JournalLineRequest(2L, null, "Rev", BigDecimal.ZERO, new BigDecimal("10.00"), null, null),
                        new JournalLineRequest(3L, null, "VAT", BigDecimal.ZERO, new BigDecimal("0.50"), null, null)
                ),
                true
        );

        assertDoesNotThrow(() -> postingService.createJournalEntry(req));
    }

    @Test
    @DisplayName("3. Cross-tenant itemId/warehouseId in StockServiceImpl is rejected without mutating stock")
    void testCrossTenantStockBlocked() {
        StockBalanceRepository sbRepo = mock(StockBalanceRepository.class);
        StockMovementRepository smRepo = mock(StockMovementRepository.class);
        ItemRepository itemRepo = mock(ItemRepository.class);
        WarehouseRepository whRepo = mock(WarehouseRepository.class);
        CostingService costingService = mock(CostingService.class);
        CompanyRepository compRepo = mock(CompanyRepository.class);

        StockServiceImpl stockService = new StockServiceImpl(sbRepo, smRepo, itemRepo, whRepo, costingService, compRepo);

        Item item1 = new Item();
        item1.setId(10L);
        item1.setCompanyId(1L);
        when(itemRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(item1));
        when(whRepo.findByCompanyIdAndId(1L, 99L)).thenReturn(Optional.empty());
        when(whRepo.existsById(99L)).thenReturn(true); // Belongs to another company

        assertThrows(ForbiddenException.class, () -> stockService.receiveStock(
                1L, 10L, 99L, BigDecimal.ONE, BigDecimal.TEN,
                MovementType.PURCHASE, StockSourceType.BILL, 1L, 1L, null));

        verify(sbRepo, never()).findByItemIdAndWarehouseIdWithLock(any(), any());
        verify(sbRepo, never()).save(any());
    }

    @Test
    @DisplayName("4. Non-admin roles load DashboardSummary without 403 and respect export permissions")
    void testDashboardAndExportRbac() {
        AccountRepository accRepo = mock(AccountRepository.class);
        JournalLineRepository jlRepo = mock(JournalLineRepository.class);
        JournalEntryRepository jeRepo = mock(JournalEntryRepository.class);
        BankAccountRepository baRepo = mock(BankAccountRepository.class);
        OpportunityRepository oppRepo = mock(OpportunityRepository.class);
        CrmPipelineStageRepository stageRepo = mock(CrmPipelineStageRepository.class);
        StockBalanceRepository sbRepo = mock(StockBalanceRepository.class);
        StockMovementRepository smRepo = mock(StockMovementRepository.class);
        ItemRepository itemRepo = mock(ItemRepository.class);
        ItemCategoryRepository icRepo = mock(ItemCategoryRepository.class);
        WarehouseRepository whRepo = mock(WarehouseRepository.class);
        ExpenseRepository expRepo = mock(ExpenseRepository.class);
        ExpenseCategoryRepository ecRepo = mock(ExpenseCategoryRepository.class);
        ArAgeingService arService = mock(ArAgeingService.class);
        ApAgeingService apService = mock(ApAgeingService.class);
        InvoiceRepository invRepo = mock(InvoiceRepository.class);
        BillRepository billRepo = mock(BillRepository.class);

        ReportServiceImpl reportService = new ReportServiceImpl(
                accRepo, jlRepo, jeRepo, baRepo, oppRepo, stageRepo, sbRepo, smRepo,
                itemRepo, icRepo, whRepo, expRepo, ecRepo, arService, apService, invRepo, billRepo);

        // Simulate EMPLOYEE / SALES_REP without REPORT_VIEW, INVOICE_VIEW, or BILL_VIEW
        currentUserMock.when(() -> CurrentUser.hasAnyAuthority(Mockito.<String[]>any())).thenReturn(false);

        when(accRepo.findByCompanyIdOrderByCodeAsc(1L)).thenReturn(Collections.emptyList());
        when(jlRepo.getAccountBalanceSummariesBetweenExcludingSourceType(eq(1L), any(), any(), eq(null), eq(JournalSourceType.CLOSING)))
                .thenReturn(Collections.emptyList());
        when(baRepo.findByCompanyIdAndIsActiveTrue(1L)).thenReturn(Collections.emptyList());
        when(jlRepo.getAccountBalanceSummaries(eq(1L), any())).thenReturn(Collections.emptyList());
        when(oppRepo.findByCompanyId(1L)).thenReturn(Collections.emptyList());
        when(stageRepo.findByCompanyIdOrderBySortOrderAsc(1L)).thenReturn(Collections.emptyList());
        when(itemRepo.findByCompanyIdAndIsActiveTrue(1L)).thenReturn(Collections.emptyList());
        when(expRepo.countAwaitingApproval(1L)).thenReturn(0L);
        when(expRepo.searchExpenses(eq(1L), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList()));
        when(jeRepo.searchJournalEntries(eq(1L), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList()));

        DashboardSummaryDto summary = reportService.getDashboardSummary(null, null);
        assertNotNull(summary);
        assertEquals(BigDecimal.ZERO, summary.accountsReceivable());
        assertEquals(BigDecimal.ZERO, summary.accountsPayable());
        verifyNoInteractions(arService, apService);

        // Export P&L must throw ForbiddenException when lacking REPORT_VIEW
        assertThrows(ForbiddenException.class,
                () -> reportService.exportReport("profit-loss", "pdf", Map.of()));

        // Export stock-valuation succeeds when user has ITEM_VIEW
        currentUserMock.when(() -> CurrentUser.hasAnyAuthority("REPORT_VIEW", "ITEM_VIEW")).thenReturn(true);
        when(whRepo.findByCompanyId(1L)).thenReturn(Collections.emptyList());
        when(icRepo.findByCompanyId(1L)).thenReturn(Collections.emptyList());
        byte[] stockPdf = reportService.exportReport("stock-valuation", "pdf", Map.of());
        assertNotNull(stockPdf);
        assertEquals("%PDF", new String(stockPdf, 0, 4));
    }

    @Test
    @DisplayName("5a. AuditEntityListener strips passwordHash and sensitive fields from snapshot")
    void testAuditEntityListenerStripsPasswordHash() throws Exception {
        User user = new User();
        user.setId(42L);
        user.setCompanyId(1L);
        user.setEmail("audit@test.com");
        user.setFullName("Audit User");
        user.setPasswordHash("$2a$12$SecretBCryptHashValue");
        user.setStatus(UserStatus.ACTIVE);

        Method toJsonMethod = AuditEntityListener.class.getDeclaredMethod("toJson", Object.class);
        toJsonMethod.setAccessible(true);
        String json = (String) toJsonMethod.invoke(null, user);

        assertNotNull(json);
        assertTrue(json.contains("audit@test.com"));
        assertFalse(json.contains("passwordHash"), "Audit JSON must not contain passwordHash field");
        assertFalse(json.contains("SecretBCryptHashValue"), "Audit JSON must not leak BCrypt hash");
    }

    @Test
    @DisplayName("5b. LocalFileStorageService rejects mismatched extension/MIME type uploads")
    void testLocalFileStorageRejectsInvalidFileTypes(@TempDir Path tempDir) {
        LocalFileStorageService storage = new LocalFileStorageService(tempDir.toString());

        // Disallowed extension (.exe) even with spoofed application/pdf content type
        MockMultipartFile spoofedExe = new MockMultipartFile(
                "file", "malware.exe", "application/pdf", "MZ".getBytes());
        assertThrows(BusinessException.class, () -> storage.store(1L, "EXPENSE", 1L, spoofedExe));

        // Allowed extension (.pdf) with disallowed content type (text/html)
        MockMultipartFile spoofedHtml = new MockMultipartFile(
                "file", "script.pdf", "text/html", "<script>alert(1)</script>".getBytes());
        assertThrows(BusinessException.class, () -> storage.store(1L, "EXPENSE", 1L, spoofedHtml));

        // Valid PDF
        MockMultipartFile validPdf = new MockMultipartFile(
                "file", "receipt.pdf", "application/pdf", "%PDF-1.4".getBytes());
        String key = storage.store(1L, "EXPENSE", 1L, validPdf);
        assertNotNull(key);
    }
}
