package com.backend.finledger;

import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesRepository;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.pdf.FinLedgerPdfTheme;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.config.DataSeeder;
import com.backend.finledger.crm.dto.LeadDto;
import com.backend.finledger.crm.dto.LeadRequest;
import com.backend.finledger.crm.dto.OpportunityDto;
import com.backend.finledger.crm.dto.OpportunityRequest;
import com.backend.finledger.crm.entity.CrmPipelineStage;
import com.backend.finledger.crm.entity.Lead;
import com.backend.finledger.crm.entity.LeadSource;
import com.backend.finledger.crm.entity.LeadStatus;
import com.backend.finledger.crm.entity.Opportunity;
import com.backend.finledger.crm.entity.StageType;
import com.backend.finledger.crm.repository.ContactRepository;
import com.backend.finledger.crm.repository.CrmPipelineStageRepository;
import com.backend.finledger.crm.repository.LeadRepository;
import com.backend.finledger.crm.repository.OpportunityRepository;
import com.backend.finledger.crm.service.CrmPipelineStageService;
import com.backend.finledger.crm.service.impl.LeadServiceImpl;
import com.backend.finledger.crm.service.impl.OpportunityServiceImpl;
import com.backend.finledger.currency.repository.CurrencyRepository;
import com.backend.finledger.expense.repository.ExpenseCategoryRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.repository.FiscalPeriodRepository;
import com.backend.finledger.ledger.repository.FiscalYearRepository;
import com.backend.finledger.report.dto.ProfitLossReportDto;
import com.backend.finledger.report.dto.ReportLineDto;
import com.backend.finledger.report.excel.ReportExcelRenderer;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.user.repository.PermissionRepository;
import com.backend.finledger.user.repository.RoleRepository;
import com.backend.finledger.user.repository.UserRepository;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BatchCUnitTest {

    private MockedStatic<CurrentUser> currentUserMock;

    @BeforeEach
    void setUpAuth() {
        currentUserMock = Mockito.mockStatic(CurrentUser.class);
        currentUserMock.when(CurrentUser::getCompanyId).thenReturn(1L);
        currentUserMock.when(CurrentUser::getUserId).thenReturn(10L);
    }

    @AfterEach
    void clearAuth() {
        if (currentUserMock != null) {
            currentUserMock.close();
        }
    }

    @Test
    void comparativeProfitLossExcelPopulatesCompareAndPctColumnsAndMergesTopHeaders() throws Exception {
        Company company = new Company();
        company.setId(1L);
        company.setLegalName("Acme Trading LLC");
        company.setBaseCurrency("AED");

        ProfitLossReportDto pl = new ProfitLossReportDto(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 3, 31),
                "PRIOR_YEAR",
                List.of(new ReportLineDto(1L, "4100", "Product Sales",
                        new BigDecimal("1000.00"), new BigDecimal("800.00"), 25.0)),
                new BigDecimal("1000.00"), new BigDecimal("800.00"),
                List.of(), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("1000.00"), new BigDecimal("800.00"),
                List.of(new ReportLineDto(2L, "5100", "Rent Expense",
                        new BigDecimal("200.00"), new BigDecimal("250.00"), -20.0)),
                new BigDecimal("200.00"), new BigDecimal("250.00"),
                new BigDecimal("800.00"), new BigDecimal("550.00")
        );

        byte[] bytes = ReportExcelRenderer.renderProfitLoss(pl, company);
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getSheet("Profit & Loss");
            assertNotNull(sheet);
            // Top header rows (0, 1, 2) merged across 5 columns (0..4)
            assertTrue(sheet.getNumMergedRegions() >= 3);

            boolean foundRevenueCompare = false;
            boolean foundNetProfitFormula = false;
            for (Row row : sheet) {
                Cell c1 = row.getCell(1);
                if (c1 != null && "Product Sales".equals(c1.getStringCellValue())) {
                    assertEquals(1000.0, row.getCell(2).getNumericCellValue(), 0.01);
                    assertEquals(800.0, row.getCell(3).getNumericCellValue(), 0.01);
                    assertNotNull(row.getCell(4));
                    foundRevenueCompare = true;
                }
                if (c1 != null && "NET PROFIT / (LOSS)".equals(c1.getStringCellValue())) {
                    assertNotNull(row.getCell(3).getCellFormula());
                    assertNotNull(row.getCell(4).getCellFormula());
                    foundNetProfitFormula = true;
                }
            }
            assertTrue(foundRevenueCompare, "Expected comparative revenue row columns 3 & 4");
            assertTrue(foundNetProfitFormula, "Expected net profit comparative formulas");
        }
    }

    @Test
    void pdfDateFormatMatchesDdMmmYyyy() {
        assertEquals("01-Apr-2026", FinLedgerPdfTheme.fmtDate(LocalDate.of(2026, 4, 1)));
    }

    @Test
    void createOpportunitySetsClosedAtOnWonAndRequiresLostReasonOnLost() {
        OpportunityRepository oppRepo = mock(OpportunityRepository.class);
        CrmPipelineStageRepository stageRepo = mock(CrmPipelineStageRepository.class);
        CrmPipelineStageService stageService = mock(CrmPipelineStageService.class);
        CustomerRepository custRepo = mock(CustomerRepository.class);
        ContactRepository contactRepo = mock(ContactRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        NumberSeriesService numberSeries = mock(NumberSeriesService.class);

        OpportunityServiceImpl service = new OpportunityServiceImpl(
                oppRepo, stageRepo, stageService, custRepo, contactRepo, userRepo, companyRepo, numberSeries);

        Company company = new Company();
        company.setId(1L);
        company.setBaseCurrency("AED");
        when(companyRepo.findById(1L)).thenReturn(Optional.of(company));
        when(numberSeries.generateNextNumber(eq(1L), any(DocType.class))).thenReturn("OPP-0001");

        CrmPipelineStage wonStage = new CrmPipelineStage();
        wonStage.setId(5L);
        wonStage.setCompanyId(1L);
        wonStage.setName("Closed Won");
        wonStage.setStageType(StageType.WON);
        wonStage.setProbabilityPct((byte) 100);
        when(stageRepo.findByCompanyIdAndId(1L, 5L)).thenReturn(Optional.of(wonStage));

        CrmPipelineStage lostStage = new CrmPipelineStage();
        lostStage.setId(6L);
        lostStage.setCompanyId(1L);
        lostStage.setName("Closed Lost");
        lostStage.setStageType(StageType.LOST);
        lostStage.setProbabilityPct((byte) 0);
        when(stageRepo.findByCompanyIdAndId(1L, 6L)).thenReturn(Optional.of(lostStage));

        when(oppRepo.save(any(Opportunity.class))).thenAnswer(inv -> {
            Opportunity o = inv.getArgument(0);
            o.setId(100L);
            return o;
        });

        com.backend.finledger.sales.entity.Customer cust = new com.backend.finledger.sales.entity.Customer();
        cust.setId(20L);
        cust.setCompanyId(1L);
        when(custRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(cust));

        OpportunityRequest wonReq = new OpportunityRequest(
                "Enterprise Deal", null, 20L, null, 5L,
                new BigDecimal("50000"), "AED", (byte) 100, LocalDate.now(), null);
        OpportunityDto wonDto = service.createOpportunity(wonReq);
        assertNotNull(wonDto.closedAt());

        OpportunityRequest lostReqMissingReason = new OpportunityRequest(
                "Lost Deal", null, null, null, 6L,
                new BigDecimal("10000"), "AED", (byte) 0, LocalDate.now(), null, "  ");
        assertThrows(BusinessException.class, () -> service.createOpportunity(lostReqMissingReason));
    }

    @Test
    void updateLeadAppliesRequestedStatusUnlessConverted() {
        LeadRepository leadRepo = mock(LeadRepository.class);
        OpportunityRepository oppRepo = mock(OpportunityRepository.class);
        CrmPipelineStageRepository stageRepo = mock(CrmPipelineStageRepository.class);
        CrmPipelineStageService stageService = mock(CrmPipelineStageService.class);
        ContactRepository contactRepo = mock(ContactRepository.class);
        CustomerRepository custRepo = mock(CustomerRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        NumberSeriesService numberSeries = mock(NumberSeriesService.class);

        LeadServiceImpl service = new LeadServiceImpl(
                leadRepo, oppRepo, stageRepo, stageService, contactRepo, custRepo, userRepo, companyRepo, numberSeries);

        Lead existing = new Lead();
        existing.setId(7L);
        existing.setCompanyId(1L);
        existing.setLeadNo("LD-0007");
        existing.setContactName("Jane Doe");
        existing.setSource(LeadSource.WEBSITE);
        existing.setStatus(LeadStatus.NEW);

        when(leadRepo.findByCompanyIdAndId(1L, 7L)).thenReturn(Optional.of(existing));
        when(leadRepo.save(any(Lead.class))).thenAnswer(inv -> inv.getArgument(0));

        LeadRequest req = new LeadRequest(
                "Acme", "Jane Doe", "jane@acme.com", null, LeadSource.WEBSITE,
                null, null, "AE", null, "Qualified via call", LeadStatus.QUALIFIED);
        LeadDto updated = service.updateLead(7L, req);
        assertEquals(LeadStatus.QUALIFIED, updated.status());
    }

    @Test
    void dataSeederSkipsAdminUserSeedingInProdProfile() throws Exception {
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        RoleRepository roleRepo = mock(RoleRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        Environment env = mock(Environment.class);

        Company company = new Company();
        company.setId(1L);
        when(companyRepo.count()).thenReturn(1L);
        when(companyRepo.findAll()).thenReturn(List.of(company));
        when(roleRepo.findAll()).thenReturn(List.of());
        when(env.getActiveProfiles()).thenReturn(new String[]{"prod"});

        DataSeeder seeder = new DataSeeder(
                mock(CurrencyRepository.class),
                companyRepo,
                mock(PermissionRepository.class),
                roleRepo,
                userRepo,
                mock(TaxRateRepository.class),
                mock(AccountRepository.class),
                mock(FiscalYearRepository.class),
                mock(FiscalPeriodRepository.class),
                mock(NumberSeriesRepository.class),
                mock(WarehouseRepository.class),
                mock(BankAccountRepository.class),
                mock(CrmPipelineStageService.class),
                mock(ExpenseCategoryRepository.class),
                mock(PasswordEncoder.class)
        );
        ReflectionTestUtils.setField(seeder, "environment", env);

        ReflectionTestUtils.invokeMethod(seeder, "seedAdminUser", company, new com.backend.finledger.user.entity.Role());
        verifyNoInteractions(userRepo);
    }
}
