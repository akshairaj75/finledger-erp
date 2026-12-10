package com.backend.finledger.company;

import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.NumberSeriesRepository;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.company.service.CompanyOnboardingService;
import com.backend.finledger.crm.service.CrmPipelineStageService;
import com.backend.finledger.currency.repository.CurrencyRepository;
import com.backend.finledger.expense.repository.ExpenseCategoryRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.FiscalYear;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.repository.FiscalPeriodRepository;
import com.backend.finledger.ledger.repository.FiscalYearRepository;
import com.backend.finledger.security.dto.RegisterCompanyRequest;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.user.entity.Permission;
import com.backend.finledger.user.entity.Role;
import com.backend.finledger.user.entity.User;
import com.backend.finledger.user.repository.PermissionRepository;
import com.backend.finledger.user.repository.RoleRepository;
import com.backend.finledger.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CompanyOnboardingTest {

    @Test
    void registerCompanyCreatesTenantAdminAndDefaults() {
        CurrencyRepository currencyRepo = mock(CurrencyRepository.class);
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        PermissionRepository permRepo = mock(PermissionRepository.class);
        RoleRepository roleRepo = mock(RoleRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        TaxRateRepository taxRepo = mock(TaxRateRepository.class);
        AccountRepository accountRepo = mock(AccountRepository.class);
        FiscalYearRepository fyRepo = mock(FiscalYearRepository.class);
        FiscalPeriodRepository fpRepo = mock(FiscalPeriodRepository.class);
        NumberSeriesRepository nsRepo = mock(NumberSeriesRepository.class);
        WarehouseRepository whRepo = mock(WarehouseRepository.class);
        BankAccountRepository bankRepo = mock(BankAccountRepository.class);
        CrmPipelineStageService stageService = mock(CrmPipelineStageService.class);
        ExpenseCategoryRepository expCatRepo = mock(ExpenseCategoryRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);

        when(companyRepo.findByCode("ACME")).thenReturn(Optional.empty());
        when(userRepo.existsByEmail("admin@acme.com")).thenReturn(false);
        when(currencyRepo.existsById("SAR")).thenReturn(true);
        when(companyRepo.save(any(Company.class))).thenAnswer(inv -> {
            Company c = inv.getArgument(0);
            c.setId(42L);
            return c;
        });
        when(permRepo.findAll()).thenReturn(List.of(new Permission("COMPANY_VIEW", "COMPANY", "View")));
        AtomicLong roleSeq = new AtomicLong(1);
        when(roleRepo.findByCompanyIdAndName(eq(42L), any())).thenReturn(Optional.empty());
        when(roleRepo.save(any(Role.class))).thenAnswer(inv -> {
            Role r = inv.getArgument(0);
            r.setId(roleSeq.getAndIncrement());
            return r;
        });
        when(accountRepo.findByCompanyIdOrderByCodeAsc(42L)).thenReturn(List.of());
        when(accountRepo.save(any(Account.class))).thenAnswer(inv -> {
            Account a = inv.getArgument(0);
            a.setId(100L);
            return a;
        });
        when(fyRepo.save(any(FiscalYear.class))).thenAnswer(inv -> {
            FiscalYear fy = inv.getArgument(0);
            fy.setId(200L);
            return fy;
        });
        when(encoder.encode("Secret123!")).thenReturn("hashed");

        CompanyOnboardingService service = new CompanyOnboardingService(
                currencyRepo, companyRepo, permRepo, roleRepo, userRepo,
                taxRepo, accountRepo, fyRepo, fpRepo, nsRepo, whRepo,
                bankRepo, stageService, expCatRepo, encoder
        );

        RegisterCompanyRequest req = new RegisterCompanyRequest(
                "acme", "Acme Trading LLC", "300000000000003", "SA", "SAR",
                (byte) 1, "Acme Admin", "ADMIN@acme.com", "Secret123!"
        );

        Company created = service.registerCompany(req);
        assertEquals(42L, created.getId());
        assertEquals("ACME", created.getCode());
        assertEquals("SAR", created.getBaseCurrency());
        verify(userRepo).save(argThat((User u) ->
                u.getCompanyId().equals(42L)
                        && "admin@acme.com".equals(u.getEmail())
                        && "hashed".equals(u.getPasswordHash())
        ));
        verify(stageService).initDefaultStagesIfEmpty(42L);
        verify(fpRepo, times(12)).save(any());
    }

    @Test
    void registerCompanyRejectsDuplicateCodeOrEmail() {
        CompanyRepository companyRepo = mock(CompanyRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CompanyOnboardingService service = new CompanyOnboardingService(
                mock(CurrencyRepository.class), companyRepo, mock(PermissionRepository.class),
                mock(RoleRepository.class), userRepo, mock(TaxRateRepository.class),
                mock(AccountRepository.class), mock(FiscalYearRepository.class),
                mock(FiscalPeriodRepository.class), mock(NumberSeriesRepository.class),
                mock(WarehouseRepository.class), mock(BankAccountRepository.class),
                mock(CrmPipelineStageService.class), mock(ExpenseCategoryRepository.class),
                mock(PasswordEncoder.class)
        );

        when(companyRepo.findByCode("ACME")).thenReturn(Optional.of(new Company()));
        RegisterCompanyRequest dupCodeReq = new RegisterCompanyRequest(
                "ACME", "Acme", null, "AE", "AED", (byte) 1, "Admin", "a@b.com", "Secret123!"
        );
        BusinessException codeEx = assertThrows(BusinessException.class, () -> service.registerCompany(dupCodeReq));
        assertEquals("COMPANY_CODE_EXISTS", codeEx.getCode());

        when(companyRepo.findByCode("NEWCO")).thenReturn(Optional.empty());
        when(userRepo.existsByEmail("taken@b.com")).thenReturn(true);
        RegisterCompanyRequest dupEmailReq = new RegisterCompanyRequest(
                "NEWCO", "NewCo", null, "AE", "AED", (byte) 1, "Admin", "taken@b.com", "Secret123!"
        );
        BusinessException emailEx = assertThrows(BusinessException.class, () -> service.registerCompany(dupEmailReq));
        assertEquals("EMAIL_ALREADY_EXISTS", emailEx.getCode());
    }
}
