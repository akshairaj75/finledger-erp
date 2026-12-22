
package com.backend.finledger.company.service;

import com.backend.finledger.banking.entity.AccountKind;
import com.backend.finledger.banking.entity.BankAccount;
import com.backend.finledger.banking.repository.BankAccountRepository;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeries;
import com.backend.finledger.common.NumberSeriesRepository;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.service.CrmPipelineStageService;
import com.backend.finledger.currency.entity.Currency;
import com.backend.finledger.currency.repository.CurrencyRepository;
import com.backend.finledger.expense.entity.ExpenseCategory;
import com.backend.finledger.expense.repository.ExpenseCategoryRepository;
import com.backend.finledger.inventory.entity.Warehouse;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.ledger.entity.*;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.repository.FiscalPeriodRepository;
import com.backend.finledger.ledger.repository.FiscalYearRepository;
import com.backend.finledger.security.dto.RegisterCompanyRequest;
import com.backend.finledger.tax.entity.TaxRate;
import com.backend.finledger.tax.entity.TaxType;
import com.backend.finledger.tax.repository.TaxRateRepository;
import com.backend.finledger.user.entity.*;
import com.backend.finledger.user.repository.PermissionRepository;
import com.backend.finledger.user.repository.RoleRepository;
import com.backend.finledger.user.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Provisions a new tenant company, its initial ADMIN user, and all default
 * master data (roles, Chart of Accounts, tax rates, fiscal year, number series,
 * default warehouse, default bank account, CRM stages, and expense categories).
 */
@Service
public class CompanyOnboardingService {

    private final CurrencyRepository currencyRepository;
    private final CompanyRepository companyRepository;
    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final TaxRateRepository taxRateRepository;
    private final AccountRepository accountRepository;
    private final FiscalYearRepository fiscalYearRepository;
    private final FiscalPeriodRepository fiscalPeriodRepository;
    private final NumberSeriesRepository numberSeriesRepository;
    private final WarehouseRepository warehouseRepository;
    private final BankAccountRepository bankAccountRepository;
    private final CrmPipelineStageService crmPipelineStageService;
    private final ExpenseCategoryRepository expenseCategoryRepository;
    private final PasswordEncoder passwordEncoder;

    public CompanyOnboardingService(
            CurrencyRepository currencyRepository,
            CompanyRepository companyRepository,
            PermissionRepository permissionRepository,
            RoleRepository roleRepository,
            UserRepository userRepository,
            TaxRateRepository taxRateRepository,
            AccountRepository accountRepository,
            FiscalYearRepository fiscalYearRepository,
            FiscalPeriodRepository fiscalPeriodRepository,
            NumberSeriesRepository numberSeriesRepository,
            WarehouseRepository warehouseRepository,
            BankAccountRepository bankAccountRepository,
            CrmPipelineStageService crmPipelineStageService,
            ExpenseCategoryRepository expenseCategoryRepository,
            PasswordEncoder passwordEncoder) {
        this.currencyRepository = currencyRepository;
        this.companyRepository = companyRepository;
        this.permissionRepository = permissionRepository;
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.taxRateRepository = taxRateRepository;
        this.accountRepository = accountRepository;
        this.fiscalYearRepository = fiscalYearRepository;
        this.fiscalPeriodRepository = fiscalPeriodRepository;
        this.numberSeriesRepository = numberSeriesRepository;
        this.warehouseRepository = warehouseRepository;
        this.bankAccountRepository = bankAccountRepository;
        this.crmPipelineStageService = crmPipelineStageService;
        this.expenseCategoryRepository = expenseCategoryRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public Company registerCompany(RegisterCompanyRequest request) {
        String code = request.companyCode().trim().toUpperCase(Locale.ROOT);
        String email = request.adminEmail().trim().toLowerCase(Locale.ROOT);

        if (companyRepository.findByCode(code).isPresent()) {
            throw new BusinessException("COMPANY_CODE_EXISTS", "Company code already exists: " + code);
        }
        if (userRepository.existsByEmail(email)) {
            throw new BusinessException("EMAIL_ALREADY_EXISTS", "A user with email " + email + " already exists");
        }

        String baseCurrency = (request.baseCurrency() != null && !request.baseCurrency().isBlank())
                ? request.baseCurrency().trim().toUpperCase(Locale.ROOT)
                : "AED";
        ensureCurrencyExists(baseCurrency);

        String countryCode = (request.countryCode() != null && !request.countryCode().isBlank())
                ? request.countryCode().trim().toUpperCase(Locale.ROOT)
                : "AE";
        byte fiscalStartMonth = request.fiscalYearStartMonth() != null ? request.fiscalYearStartMonth() : (byte) 1;

        Company company = new Company();
        company.setCode(code);
        company.setLegalName(request.legalName().trim());
        company.setTrn(request.trn() != null && !request.trn().isBlank() ? request.trn().trim() : null);
        company.setCountryCode(countryCode);
        company.setBaseCurrency(baseCurrency);
        company.setFiscalYearStartMonth(fiscalStartMonth);
        company.setEmail(email);
        company.setIsActive(true);
        Company savedCompany = companyRepository.save(company);

        Map<String, Role> roles = provisionCompanyDefaults(savedCompany);

        User admin = new User();
        admin.setCompanyId(savedCompany.getId());
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(request.password()));
        admin.setFullName(request.adminFullName().trim());
        admin.setStatus(UserStatus.ACTIVE);
        admin.setFailedAttempts((byte) 0);
        Role adminRole = roles.get("ADMIN");
        if (adminRole != null) {
            admin.setRoles(Set.of(adminRole));
        }
        userRepository.save(admin);

        return savedCompany;
    }

    public Map<String, Role> provisionCompanyDefaults(Company company) {
        Map<String, Permission> permissions = ensurePermissions();
        Map<String, Role> roles = seedDefaultRoles(company, permissions);
        seedChartOfAccounts(company);
        seedTaxRates(company);
        seedFiscalYearAndPeriods(company);
        seedNumberSeries(company);
        seedDefaultWarehouse(company);
        seedDefaultBankAccount(company);
        crmPipelineStageService.initDefaultStagesIfEmpty(company.getId());
        seedDefaultExpenseCategories(company);
        return roles;
    }

    private void ensureCurrencyExists(String code) {
        if (!currencyRepository.existsById(code)) {
            currencyRepository.save(new Currency(code, code, code, (byte) 2));
        }
    }

    private Map<String, Permission> ensurePermissions() {
        List<Permission> existing = permissionRepository.findAll();
        Map<String, Permission> map = new HashMap<>();
        for (Permission p : existing) {
            map.put(p.getCode(), p);
        }
        if (map.isEmpty()) {
            List<String> coreCodes = List.of(
                    "COMPANY_VIEW", "COMPANY_EDIT", "SETTINGS_VIEW", "SETTINGS_EDIT",
                    "USER_VIEW", "USER_CREATE", "USER_EDIT", "ROLE_VIEW", "ROLE_EDIT",
                    "ACCOUNT_VIEW", "ACCOUNT_CREATE", "ACCOUNT_EDIT",
                    "JOURNAL_VIEW", "JOURNAL_CREATE", "JOURNAL_POST", "JOURNAL_VOID", "LEDGER_VIEW",
                    "CUSTOMER_VIEW", "CUSTOMER_CREATE", "CUSTOMER_EDIT",
                    "INVOICE_VIEW", "INVOICE_CREATE", "INVOICE_SEND", "INVOICE_VOID",
                    "RECEIPT_VIEW", "RECEIPT_CREATE", "RECEIPT_VOID",
                    "VENDOR_VIEW", "VENDOR_CREATE", "VENDOR_EDIT",
                    "BILL_VIEW", "BILL_CREATE", "BILL_APPROVE", "BILL_VOID",
                    "PAYMENT_VIEW", "PAYMENT_CREATE", "PAYMENT_VOID",
                    "ITEM_VIEW", "ITEM_CREATE", "ITEM_EDIT", "STOCK_ADJUST", "STOCK_TRANSFER",
                    "EXPENSE_VIEW", "EXPENSE_CREATE", "EXPENSE_APPROVE", "EXPENSE_REIMBURSE",
                    "LEAD_VIEW", "LEAD_CREATE", "LEAD_EDIT", "LEAD_CONVERT",
                    "OPPORTUNITY_VIEW", "OPPORTUNITY_CREATE", "OPPORTUNITY_EDIT",
                    "QUOTATION_VIEW", "QUOTATION_CREATE", "QUOTATION_SEND", "QUOTATION_CONVERT", "CRM_VIEW_ALL",
                    "BANK_RECONCILE", "DASHBOARD_VIEW", "REPORT_VIEW",
                    "TAX_RATE_VIEW", "TAX_RATE_EDIT", "CURRENCY_VIEW", "CURRENCY_EDIT"
            );
            for (String code : coreCodes) {
                Permission saved = permissionRepository.findByCode(code)
                        .orElseGet(() -> permissionRepository.save(new Permission(code, "CORE", code)));
                map.put(saved.getCode(), saved);
            }
        }
        return map;
    }

    private Map<String, Role> seedDefaultRoles(Company company, Map<String, Permission> perms) {
        Map<String, Role> roleMap = new HashMap<>();
        roleMap.put("ADMIN", getOrCreateRole(company.getId(), "ADMIN", "Owner / IT Administrator with all permissions", new HashSet<>(perms.values())));
        roleMap.put("ACCOUNTANT", getOrCreateRole(company.getId(), "ACCOUNTANT", "Finance team: GL, posting, banking, and reports",
                collectPerms(perms, "COMPANY_VIEW", "SETTINGS_VIEW", "ACCOUNT_VIEW", "ACCOUNT_CREATE", "ACCOUNT_EDIT",
                        "JOURNAL_VIEW", "JOURNAL_CREATE", "JOURNAL_POST", "JOURNAL_VOID", "LEDGER_VIEW",
                        "INVOICE_VIEW", "RECEIPT_VIEW", "BILL_VIEW", "PAYMENT_VIEW",
                        "EXPENSE_VIEW", "EXPENSE_APPROVE", "EXPENSE_REIMBURSE",
                        "BANK_RECONCILE", "DASHBOARD_VIEW", "REPORT_VIEW", "TAX_RATE_VIEW", "CURRENCY_VIEW")));
        Set<Permission> salesRepPerms = collectPerms(perms,
                "DASHBOARD_VIEW", "LEAD_VIEW", "LEAD_CREATE", "LEAD_EDIT",
                "OPPORTUNITY_VIEW", "OPPORTUNITY_CREATE", "OPPORTUNITY_EDIT",
                "QUOTATION_VIEW", "QUOTATION_CREATE", "QUOTATION_SEND",
                "CUSTOMER_VIEW", "ITEM_VIEW", "INVOICE_VIEW", "INVOICE_CREATE");
        roleMap.put("SALES_REP", getOrCreateRole(company.getId(), "SALES_REP", "Sales staff: leads, pipeline, quotes and draft invoices", salesRepPerms));
        Set<Permission> salesMgrPerms = new HashSet<>(salesRepPerms);
        salesMgrPerms.addAll(collectPerms(perms, "CRM_VIEW_ALL", "LEAD_CONVERT", "QUOTATION_CONVERT", "CUSTOMER_CREATE", "CUSTOMER_EDIT", "REPORT_VIEW"));
        roleMap.put("SALES_MANAGER", getOrCreateRole(company.getId(), "SALES_MANAGER", "Sales head: all CRM records, pipeline and conversions", salesMgrPerms));
        roleMap.put("AR_CLERK", getOrCreateRole(company.getId(), "AR_CLERK", "Finance assistant: invoices and receipts",
                collectPerms(perms, "DASHBOARD_VIEW", "CUSTOMER_VIEW", "CUSTOMER_CREATE", "CUSTOMER_EDIT",
                        "INVOICE_VIEW", "INVOICE_CREATE", "INVOICE_SEND", "RECEIPT_VIEW", "RECEIPT_CREATE", "ITEM_VIEW", "TAX_RATE_VIEW")));
        roleMap.put("AP_CLERK", getOrCreateRole(company.getId(), "AP_CLERK", "Finance assistant: bills and vendor payments",
                collectPerms(perms, "DASHBOARD_VIEW", "VENDOR_VIEW", "VENDOR_CREATE", "VENDOR_EDIT",
                        "BILL_VIEW", "BILL_CREATE", "BILL_APPROVE", "PAYMENT_VIEW", "PAYMENT_CREATE", "ITEM_VIEW", "TAX_RATE_VIEW")));
        roleMap.put("STOREKEEPER", getOrCreateRole(company.getId(), "STOREKEEPER", "Warehouse staff: stock adjustments and transfers",
                collectPerms(perms, "DASHBOARD_VIEW", "ITEM_VIEW", "ITEM_CREATE", "ITEM_EDIT", "STOCK_ADJUST", "STOCK_TRANSFER")));
        roleMap.put("EMPLOYEE", getOrCreateRole(company.getId(), "EMPLOYEE", "All staff: submit and view personal expense claims",
                collectPerms(perms, "DASHBOARD_VIEW", "EXPENSE_VIEW", "EXPENSE_CREATE")));
        roleMap.put("VIEWER", getOrCreateRole(company.getId(), "VIEWER", "Auditor / Management read-only access",
                collectPerms(perms, "DASHBOARD_VIEW", "REPORT_VIEW", "COMPANY_VIEW", "ACCOUNT_VIEW", "JOURNAL_VIEW",
                        "INVOICE_VIEW", "BILL_VIEW", "ITEM_VIEW", "CUSTOMER_VIEW", "VENDOR_VIEW")));
        return roleMap;
    }

    private Role getOrCreateRole(Long companyId, String name, String desc, Set<Permission> permissions) {
        return roleRepository.findByCompanyIdAndName(companyId, name)
                .orElseGet(() -> {
                    Role role = new Role(companyId, name, desc);
                    role.setPermissions(permissions);
                    return roleRepository.save(role);
                });
    }

    private Set<Permission> collectPerms(Map<String, Permission> perms, String... codes) {
        Set<Permission> result = new HashSet<>();
        for (String c : codes) {
            if (perms.containsKey(c)) {
                result.add(perms.get(c));
            }
        }
        return result;
    }

    private void seedChartOfAccounts(Company company) {
        if (!accountRepository.findByCompanyIdOrderByCodeAsc(company.getId()).isEmpty()) return;
        Account assets = saveAccount(company.getId(), "1000", "Assets", AccountType.ASSET, null, null, true, NormalBalance.DEBIT, true);
        Account cashBank = saveAccount(company.getId(), "1100", "Cash & Bank", AccountType.ASSET, "CURRENT_ASSET", assets.getId(), true, NormalBalance.DEBIT, true);
        saveAccount(company.getId(), "1110", "Main Bank Account", AccountType.ASSET, "CURRENT_ASSET", cashBank.getId(), false, NormalBalance.DEBIT, false);
        saveAccount(company.getId(), "1120", "Petty Cash", AccountType.ASSET, "CURRENT_ASSET", cashBank.getId(), false, NormalBalance.DEBIT, false);
        saveAccount(company.getId(), "1200", "Accounts Receivable", AccountType.ASSET, "CURRENT_ASSET", assets.getId(), false, NormalBalance.DEBIT, true);
        saveAccount(company.getId(), "1300", "Inventory", AccountType.ASSET, "CURRENT_ASSET", assets.getId(), false, NormalBalance.DEBIT, true);
        saveAccount(company.getId(), "1400", "VAT Recoverable (Input)", AccountType.ASSET, "CURRENT_ASSET", assets.getId(), false, NormalBalance.DEBIT, true);

        Account liabilities = saveAccount(company.getId(), "2000", "Liabilities", AccountType.LIABILITY, null, null, true, NormalBalance.CREDIT, true);
        saveAccount(company.getId(), "2100", "Accounts Payable", AccountType.LIABILITY, "CURRENT_LIABILITY", liabilities.getId(), false, NormalBalance.CREDIT, true);
        saveAccount(company.getId(), "2150", "Employee Reimbursements Payable", AccountType.LIABILITY, "CURRENT_LIABILITY", liabilities.getId(), false, NormalBalance.CREDIT, true);
        saveAccount(company.getId(), "2200", "VAT Payable (Output)", AccountType.LIABILITY, "CURRENT_LIABILITY", liabilities.getId(), false, NormalBalance.CREDIT, true);
        saveAccount(company.getId(), "2300", "Accrued Expenses", AccountType.LIABILITY, "CURRENT_LIABILITY", liabilities.getId(), false, NormalBalance.CREDIT, false);

        Account equity = saveAccount(company.getId(), "3000", "Equity", AccountType.EQUITY, null, null, true, NormalBalance.CREDIT, true);
        saveAccount(company.getId(), "3100", "Owner's Capital", AccountType.EQUITY, "EQUITY", equity.getId(), false, NormalBalance.CREDIT, false);
        saveAccount(company.getId(), "3200", "Retained Earnings", AccountType.EQUITY, "EQUITY", equity.getId(), false, NormalBalance.CREDIT, true);

        Account revenue = saveAccount(company.getId(), "4000", "Revenue", AccountType.INCOME, null, null, true, NormalBalance.CREDIT, true);
        saveAccount(company.getId(), "4100", "Product Sales", AccountType.INCOME, "REVENUE", revenue.getId(), false, NormalBalance.CREDIT, false);
        saveAccount(company.getId(), "4200", "Service Income", AccountType.INCOME, "REVENUE", revenue.getId(), false, NormalBalance.CREDIT, false);
        saveAccount(company.getId(), "4900", "Realized Foreign Exchange Gain", AccountType.INCOME, "OTHER_INCOME", revenue.getId(), false, NormalBalance.CREDIT, true);

        Account expenses = saveAccount(company.getId(), "5000", "Expenses", AccountType.EXPENSE, null, null, true, NormalBalance.DEBIT, true);
        saveAccount(company.getId(), "5100", "Cost of Goods Sold", AccountType.EXPENSE, "COGS", expenses.getId(), false, NormalBalance.DEBIT, true);
        saveAccount(company.getId(), "5150", "Inventory Adjustments", AccountType.EXPENSE, "COGS", expenses.getId(), false, NormalBalance.DEBIT, false);
        saveAccount(company.getId(), "5200", "Salaries & Wages", AccountType.EXPENSE, "OPERATING_EXPENSE", expenses.getId(), false, NormalBalance.DEBIT, false);
        saveAccount(company.getId(), "5210", "Rent Expense", AccountType.EXPENSE, "OPERATING_EXPENSE", expenses.getId(), false, NormalBalance.DEBIT, false);
        saveAccount(company.getId(), "6100", "Travel & Operating Expenses", AccountType.EXPENSE, "OPERATING_EXPENSE", expenses.getId(), false, NormalBalance.DEBIT, false);
        saveAccount(company.getId(), "6200", "Realized Foreign Exchange Loss", AccountType.EXPENSE, "OPERATING_EXPENSE", expenses.getId(), false, NormalBalance.DEBIT, true);
    }

    private Account saveAccount(Long companyId, String code, String name, AccountType type, String subType,
                                Long parentId, boolean isGroup, NormalBalance normalBalance, boolean isSystem) {
        Account account = new Account(companyId, code, name, type, subType, parentId, isGroup, normalBalance);
        account.setIsSystem(isSystem);
        account.setIsActive(true);
        return accountRepository.save(account);
    }

    private void seedTaxRates(Company company) {
        Long vatOutputId = accountRepository.findByCompanyIdAndCode(company.getId(), "2200").map(Account::getId).orElse(null);
        Long vatInputId = accountRepository.findByCompanyIdAndCode(company.getId(), "1400").map(Account::getId).orElse(null);
        List<TaxRate> defaults = List.of(
                new TaxRate(company.getId(), "VAT5", "UAE Standard VAT 5%", new BigDecimal("5.0000"), TaxType.STANDARD),
                new TaxRate(company.getId(), "VAT15", "KSA Standard VAT 15%", new BigDecimal("15.0000"), TaxType.STANDARD),
                new TaxRate(company.getId(), "ZR", "Zero-Rated 0%", new BigDecimal("0.0000"), TaxType.ZERO),
                new TaxRate(company.getId(), "EX", "Exempt 0%", new BigDecimal("0.0000"), TaxType.EXEMPT)
        );
        for (TaxRate tr : defaults) {
            if (taxRateRepository.findByCompanyIdAndCode(company.getId(), tr.getCode()).isEmpty()) {
                tr.setSalesAccountId(vatOutputId);
                tr.setPurchaseAccountId(vatInputId);
                taxRateRepository.save(tr);
            }
        }
    }

    private void seedFiscalYearAndPeriods(Company company) {
        int currentYear = LocalDate.now().getYear();
        String fyName = "FY" + currentYear;
        if (fiscalYearRepository.findByCompanyIdAndName(company.getId(), fyName).isPresent()) return;

        LocalDate start = LocalDate.of(currentYear, 1, 1);
        LocalDate end = LocalDate.of(currentYear, 12, 31);
        FiscalYear fy = fiscalYearRepository.save(new FiscalYear(company.getId(), fyName, start, end));

        LocalDate current = start;
        byte periodNo = 1;
        while (!current.isAfter(end) && periodNo <= 12) {
            LocalDate periodEnd = current.withDayOfMonth(current.lengthOfMonth());
            if (periodEnd.isAfter(end)) periodEnd = end;
            fiscalPeriodRepository.save(new FiscalPeriod(fy.getId(), periodNo, current, periodEnd));
            current = periodEnd.plusDays(1);
            periodNo++;
        }
    }

    private void seedNumberSeries(Company company) {
        Map<DocType, String> prefixes = new LinkedHashMap<>();
        prefixes.put(DocType.JOURNAL, "JV-{YYYY}-");
        prefixes.put(DocType.INVOICE, "INV-");
        prefixes.put(DocType.BILL, "BILL-");
        prefixes.put(DocType.RECEIPT, "RCT-");
        prefixes.put(DocType.PAYMENT, "PAY-");
        prefixes.put(DocType.CREDIT_NOTE, "CRN-");
        prefixes.put(DocType.DEBIT_NOTE, "DN-");
        prefixes.put(DocType.QUOTATION, "QT-");
        prefixes.put(DocType.LEAD, "LEAD-");
        prefixes.put(DocType.OPPORTUNITY, "OPP-");
        prefixes.put(DocType.EXPENSE, "EXP-{YYYY}-");
        prefixes.put(DocType.ADJUSTMENT, "ADJ-");
        prefixes.put(DocType.TRANSFER, "TRF-");
        prefixes.put(DocType.DELIVERY_NOTE, "DLV-");

        for (Map.Entry<DocType, String> entry : prefixes.entrySet()) {
            if (numberSeriesRepository.findByCompanyIdAndDocType(company.getId(), entry.getKey()).isEmpty()) {
                numberSeriesRepository.save(new NumberSeries(company.getId(), entry.getKey(), entry.getValue(), 1, (byte) 4));
            }
        }
    }

    private void seedDefaultWarehouse(Company company) {
        if (warehouseRepository.findByCompanyId(company.getId()).isEmpty()) {
            Warehouse wh = new Warehouse();
            wh.setCompanyId(company.getId());
            wh.setCode("WH-DEFAULT");
            wh.setName("Main Operating Warehouse");
            wh.setIsDefault(true);
            wh.setIsActive(true);
            warehouseRepository.save(wh);
        }
    }

    private void seedDefaultBankAccount(Company company) {
        if (bankAccountRepository.findByCompanyId(company.getId()).isEmpty()) {
            accountRepository.findByCompanyIdAndCode(company.getId(), "1110").ifPresent(glAcc -> {
                BankAccount ba = new BankAccount();
                ba.setCompanyId(company.getId());
                ba.setName("Main Bank Account");
                ba.setCurrencyCode(company.getBaseCurrency());
                ba.setGlAccountId(glAcc.getId());
                ba.setAccountKind(AccountKind.BANK);
                ba.setIsActive(true);
                bankAccountRepository.save(ba);
            });
        }
    }

    private void seedDefaultExpenseCategories(Company company) {
        if (expenseCategoryRepository.findByCompanyIdOrderByNameAsc(company.getId()).isEmpty()) {
            Long expenseAccId = accountRepository.findByCompanyIdAndCode(company.getId(), "6100")
                    .or(() -> accountRepository.findByCompanyIdAndCode(company.getId(), "5210"))
                    .map(Account::getId)
                    .orElse(null);
            if (expenseAccId != null) {
                Long vat5Id = taxRateRepository.findByCompanyIdAndCode(company.getId(), "VAT5")
                        .map(TaxRate::getId).orElse(null);
                expenseCategoryRepository.save(new ExpenseCategory(company.getId(), "Travel & Fuel", expenseAccId, vat5Id, new BigDecimal("1500.00"), true, true));
                expenseCategoryRepository.save(new ExpenseCategory(company.getId(), "Business Meals", expenseAccId, vat5Id, new BigDecimal("350.00"), true, true));
                expenseCategoryRepository.save(new ExpenseCategory(company.getId(), "Office Supplies", expenseAccId, vat5Id, new BigDecimal("500.00"), true, true));
                expenseCategoryRepository.save(new ExpenseCategory(company.getId(), "Software & Subscriptions", expenseAccId, vat5Id, null, false, true));
            }
        }
    }
}
