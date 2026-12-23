package com.backend.finledger.sales.service.impl;

import com.backend.finledger.attachment.service.FileStorageService;
import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.DocType;
import com.backend.finledger.common.NumberSeriesService;
import com.backend.finledger.common.PageResponse;
import com.backend.finledger.common.pdf.FinLedgerPdfTheme;
import com.backend.finledger.common.pdf.PdfBillingHelper;
import com.backend.finledger.common.pdf.PdfBrandingHeaderBuilder;
import com.backend.finledger.common.pdf.PdfCellRenderers;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.crm.dto.ConvertToInvoiceResponse;
import com.backend.finledger.crm.entity.Quotation;
import com.backend.finledger.crm.entity.QuotationLine;
import com.backend.finledger.crm.entity.QuotationStatus;
import com.backend.finledger.crm.repository.QuotationRepository;
import com.backend.finledger.inventory.entity.*;
import com.backend.finledger.inventory.repository.ItemRepository;
import com.backend.finledger.inventory.repository.StockBalanceRepository;
import com.backend.finledger.inventory.repository.WarehouseRepository;
import com.backend.finledger.inventory.service.StockService;
import com.backend.finledger.ledger.dto.JournalEntryDto;
import com.backend.finledger.ledger.dto.JournalLineRequest;
import com.backend.finledger.ledger.dto.SourceDocumentPostingRequest;
import com.backend.finledger.ledger.entity.Account;
import com.backend.finledger.ledger.entity.AccountType;
import com.backend.finledger.ledger.entity.JournalSourceType;
import com.backend.finledger.ledger.repository.AccountRepository;
import com.backend.finledger.ledger.service.PostingService;
import com.backend.finledger.sales.dto.*;
import com.backend.finledger.sales.entity.*;
import com.backend.finledger.sales.repository.CustomerRepository;
import com.backend.finledger.sales.repository.DeliveryNoteRepository;
import com.backend.finledger.sales.repository.InvoiceRepository;
import com.backend.finledger.sales.service.DeliveryNoteService;
import com.backend.finledger.sales.service.InvoiceService;
import com.backend.finledger.security.CurrentUser;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class DeliveryNoteServiceImpl implements DeliveryNoteService {

    private final DeliveryNoteRepository deliveryNoteRepository;
    private final QuotationRepository quotationRepository;
    private final CustomerRepository customerRepository;
    private final ItemRepository itemRepository;
    private final WarehouseRepository warehouseRepository;
    private final AccountRepository accountRepository;
    private final CompanyRepository companyRepository;
    private final InvoiceRepository invoiceRepository;
    private final NumberSeriesService numberSeriesService;
    private final StockService stockService;
    private final PostingService postingService;
    private final InvoiceService invoiceService;

    @Autowired(required = false)
    private FileStorageService fileStorageService;

    @Autowired(required = false)
    private StockBalanceRepository stockBalanceRepository;

    public void setStockBalanceRepository(StockBalanceRepository stockBalanceRepository) {
        this.stockBalanceRepository = stockBalanceRepository;
    }

    public DeliveryNoteServiceImpl(
            DeliveryNoteRepository deliveryNoteRepository,
            QuotationRepository quotationRepository,
            CustomerRepository customerRepository,
            ItemRepository itemRepository,
            WarehouseRepository warehouseRepository,
            AccountRepository accountRepository,
            CompanyRepository companyRepository,
            InvoiceRepository invoiceRepository,
            NumberSeriesService numberSeriesService,
            StockService stockService,
            PostingService postingService,
            InvoiceService invoiceService) {
        this.deliveryNoteRepository = deliveryNoteRepository;
        this.quotationRepository = quotationRepository;
        this.customerRepository = customerRepository;
        this.itemRepository = itemRepository;
        this.warehouseRepository = warehouseRepository;
        this.accountRepository = accountRepository;
        this.companyRepository = companyRepository;
        this.invoiceRepository = invoiceRepository;
        this.numberSeriesService = numberSeriesService;
        this.stockService = stockService;
        this.postingService = postingService;
        this.invoiceService = invoiceService;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<DeliveryNoteDto> listDeliveryNotes(DeliveryNoteStatus status, String search, Pageable pageable) {
        Long companyId = CurrentUser.getCompanyId();
        String pattern = (search != null && !search.isBlank()) ? search.trim() : null;
        Page<DeliveryNote> page = deliveryNoteRepository.search(companyId, status, pattern, pageable);
        List<DeliveryNoteDto> dtos = page.getContent().stream().map(this::mapToDto).toList();
        return new PageResponse<>(dtos, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    @Override
    @Transactional(readOnly = true)
    public DeliveryNoteDto getDeliveryNoteById(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        DeliveryNote dn = deliveryNoteRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("DELIVERY_NOTE_NOT_FOUND", "Delivery note not found with id: " + id));
        return mapToDto(dn);
    }

    @Override
    public DeliveryNoteDto createFromQuotation(Long quotationId) {
        Long companyId = CurrentUser.getCompanyId();
        Quotation quotation = quotationRepository.findByCompanyIdAndId(companyId, quotationId)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND", "Quotation not found with id: " + quotationId));

        if (quotation.getStatus() != QuotationStatus.ACCEPTED) {
            throw new BusinessException("QUOTATION_NOT_ACCEPTED", "Delivery note can only be created from an ACCEPTED quotation");
        }
        if (quotation.getCustomerId() == null) {
            throw new BusinessException("CUSTOMER_REQUIRED", "Quotation must be linked to a customer before creating a delivery note");
        }

        List<DeliveryNote> existing = deliveryNoteRepository.findByCompanyIdAndQuotationId(companyId, quotationId)
                .stream()
                .filter(d -> d.getStatus() != DeliveryNoteStatus.VOID)
                .toList();
        DeliveryNote openDraft = existing.stream()
                .filter(d -> d.getStatus() == DeliveryNoteStatus.DRAFT)
                .findFirst()
                .orElse(null);
        if (openDraft != null) {
            return mapToDto(openDraft);
        }

        Map<Long, BigDecimal> alreadyAllocated = existing.isEmpty()
                ? Map.of()
                : computeAlreadyAllocatedByQuotationLine(companyId, quotationId, null);

        List<QuotationLine> linesToDeliver = new ArrayList<>();
        Map<Long, BigDecimal> remainingByQlId = new java.util.HashMap<>();
        for (QuotationLine ql : quotation.getLines()) {
            BigDecimal allocated = ql.getId() != null
                    ? alreadyAllocated.getOrDefault(ql.getId(), BigDecimal.ZERO)
                    : BigDecimal.ZERO;
            BigDecimal remaining = ql.getQuantity().subtract(allocated);
            if (remaining.compareTo(BigDecimal.ZERO) > 0) {
                linesToDeliver.add(ql);
                if (ql.getId() != null) {
                    remainingByQlId.put(ql.getId(), remaining);
                }
            }
        }
        if (!existing.isEmpty() && linesToDeliver.isEmpty()) {
            return mapToDto(existing.get(0));
        }

        Customer customer = customerRepository.findByCompanyIdAndId(companyId, quotation.getCustomerId())
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found"));
        Warehouse defaultWh = warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(companyId)
                .orElseGet(() -> warehouseRepository.findByCompanyId(companyId).stream().findFirst().orElse(null));

        DeliveryNote dn = new DeliveryNote();
        dn.setCompanyId(companyId);
        dn.setDeliveryNo(numberSeriesService.generateNextNumber(companyId, DocType.DELIVERY_NOTE));
        dn.setQuotationId(quotation.getId());
        dn.setCustomerId(customer.getId());
        dn.setWarehouseId(defaultWh != null ? defaultWh.getId() : null);
        dn.setDeliveryDate(LocalDate.now());
        dn.setStatus(DeliveryNoteStatus.DRAFT);
        dn.setShippingAddress(customer.getBillingAddress());
        dn.setNotes(existing.isEmpty()
                ? "Created from Quotation " + quotation.getQuotationNo()
                : "Remaining delivery from Quotation " + quotation.getQuotationNo());

        short lineNo = 1;
        for (QuotationLine ql : linesToDeliver) {
            DeliveryNoteLine dnl = new DeliveryNoteLine();
            dnl.setLineNo(lineNo++);
            dnl.setQuotationLineId(ql.getId());
            dnl.setItemId(ql.getItemId());
            dnl.setDescription(ql.getDescription());
            BigDecimal qty = ql.getId() != null
                    ? remainingByQlId.getOrDefault(ql.getId(), ql.getQuantity())
                    : ql.getQuantity();
            dnl.setQuantity(qty);
            dnl.setWarehouseId(defaultWh != null ? defaultWh.getId() : null);
            dn.addLine(dnl);
        }

        DeliveryNote saved = deliveryNoteRepository.save(dn);
        return mapToDto(saved);
    }

    @Override
    public DeliveryNoteDto updateDeliveryNote(Long id, DeliveryNoteRequest request) {
        Long companyId = CurrentUser.getCompanyId();
        DeliveryNote dn = deliveryNoteRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("DELIVERY_NOTE_NOT_FOUND", "Delivery note not found with id: " + id));

        if (dn.getStatus() != DeliveryNoteStatus.DRAFT) {
            throw new BusinessException("DELIVERY_NOTE_NOT_EDITABLE", "Only DRAFT delivery notes can be edited");
        }

        if (dn.getQuotationId() != null) {
            validateRequestLinesAgainstQuotation(companyId, dn.getQuotationId(), dn.getId(), request.lines());
        }

        dn.setDeliveryDate(request.deliveryDate());
        dn.setWarehouseId(request.warehouseId());
        dn.setDriverName(request.driverName());
        dn.setVehicleNo(request.vehicleNo());
        dn.setShippingAddress(request.shippingAddress());
        dn.setNotes(request.notes());

        dn.getLines().clear();
        short lineNo = 1;
        for (DeliveryNoteLineRequest lr : request.lines()) {
            DeliveryNoteLine dnl = new DeliveryNoteLine();
            dnl.setLineNo(lr.lineNo() != null ? lr.lineNo() : lineNo);
            lineNo++;
            dnl.setQuotationLineId(lr.quotationLineId());
            dnl.setItemId(lr.itemId());
            dnl.setDescription(lr.description());
            dnl.setQuantity(lr.quantity());
            dnl.setWarehouseId(lr.warehouseId() != null ? lr.warehouseId() : request.warehouseId());
            dn.addLine(dnl);
        }

        DeliveryNote saved = deliveryNoteRepository.save(dn);
        return mapToDto(saved);
    }

    @Override
    public DeliveryNoteDto dispatchDeliveryNote(Long id) {
        return dispatchDeliveryNote(id, false);
    }

    @Override
    public DeliveryNoteDto dispatchDeliveryNote(Long id, boolean createBackorder) {
        Long companyId = CurrentUser.getCompanyId();
        DeliveryNote dn = deliveryNoteRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("DELIVERY_NOTE_NOT_FOUND", "Delivery note not found with id: " + id));

        if (dn.getStatus() != DeliveryNoteStatus.DRAFT) {
            throw new BusinessException("INVALID_STATUS", "Only DRAFT delivery notes can be dispatched");
        }

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));

        Long defaultWhId = warehouseRepository.findFirstByCompanyIdAndIsDefaultTrue(companyId)
                .or(() -> warehouseRepository.findByCompanyId(companyId).stream().findFirst())
                .map(Warehouse::getId)
                .orElse(null);

        Map<Long, QuotationLine> qlById = Map.of();
        Map<Long, BigDecimal> alreadyAllocatedByQlId = Map.of();
        if (dn.getQuotationId() != null) {
            Quotation q = quotationRepository.findByCompanyIdAndId(companyId, dn.getQuotationId())
                    .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND",
                            "Quotation not found with id: " + dn.getQuotationId()));
            qlById = q.getLines().stream()
                    .filter(ql -> ql.getId() != null)
                    .collect(Collectors.toMap(QuotationLine::getId, Function.identity(), (a, b) -> a));
            alreadyAllocatedByQlId = computeAlreadyAllocatedByQuotationLine(companyId, dn.getQuotationId(), dn.getId());
            validateDeliveryLinesAgainstQuotation(dn.getLines(), qlById, alreadyAllocatedByQlId);
        }

        List<DeliveryNoteLine> backorderLines = new ArrayList<>();
        List<JournalLineRequest> journalLines = new ArrayList<>();
        for (DeliveryNoteLine line : dn.getLines()) {
            if (line.getItemId() == null) continue;
            Item item = itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).orElse(null);
            if (item == null || item.getItemType() != ItemType.INVENTORY) continue;

            Long whId = line.getWarehouseId() != null ? line.getWarehouseId() : dn.getWarehouseId();
            if (whId == null) {
                whId = defaultWhId;
            }
            if (whId == null) {
                throw new BusinessException("WAREHOUSE_REQUIRED", "No warehouse configured for dispatch");
            }

            QuotationLine ql = line.getQuotationLineId() != null ? qlById.get(line.getQuotationLineId()) : null;
            BigDecimal allocatedBefore = line.getQuotationLineId() != null
                    ? alreadyAllocatedByQlId.getOrDefault(line.getQuotationLineId(), BigDecimal.ZERO)
                    : BigDecimal.ZERO;
            BigDecimal remainingAllowed = (ql != null && ql.getQuantity() != null)
                    ? ql.getQuantity().subtract(allocatedBefore)
                    : line.getQuantity();
            BigDecimal remainingAfter = remainingAllowed.subtract(line.getQuantity());
            boolean sameAsDefaultWh = defaultWhId != null && whId.equals(defaultWhId);
            BigDecimal reservedToConsume = (dn.getQuotationId() != null && sameAsDefaultWh) ? line.getQuantity() : BigDecimal.ZERO;
            StockMovement sm = stockService.issueStock(
                    companyId,
                    item.getId(),
                    whId,
                    line.getQuantity(),
                    MovementType.SALE,
                    StockSourceType.DELIVERY_NOTE,
                    dn.getId(),
                    line.getId(),
                    null,
                    reservedToConsume,
                    dn.getDeliveryDate()
            );

            if (createBackorder && dn.getQuotationId() != null && remainingAfter.compareTo(BigDecimal.ZERO) > 0) {
                DeliveryNoteLine boLine = new DeliveryNoteLine();
                boLine.setQuotationLineId(line.getQuotationLineId());
                boLine.setItemId(line.getItemId());
                boLine.setDescription(line.getDescription());
                boLine.setQuantity(remainingAfter);
                boLine.setWarehouseId(whId);
                backorderLines.add(boLine);
            } else if (dn.getQuotationId() != null && defaultWhId != null && stockBalanceRepository != null) {
                BigDecimal extraToRelease = sameAsDefaultWh ? remainingAfter : remainingAllowed;
                if (extraToRelease.compareTo(BigDecimal.ZERO) > 0) {
                    stockBalanceRepository.findByItemIdAndWarehouseIdWithLock(item.getId(), defaultWhId)
                            .ifPresent(balance -> {
                                BigDecimal curRes = balance.getQtyReserved() != null
                                        ? balance.getQtyReserved() : BigDecimal.ZERO;
                                BigDecimal updated = curRes.subtract(extraToRelease);
                                balance.setQtyReserved(updated.compareTo(BigDecimal.ZERO) > 0 ? updated : BigDecimal.ZERO);
                                stockBalanceRepository.save(balance);
                            });
                }
            }

            line.setUnitCost(sm.getUnitCost());
            BigDecimal cogsVal = line.getQuantity().multiply(sm.getUnitCost()).setScale(2, RoundingMode.HALF_UP);
            if (cogsVal.compareTo(BigDecimal.ZERO) > 0) {
                Long cogsAcc = item.getCogsAccountId();
                if (cogsAcc == null) {
                    cogsAcc = accountRepository.findByCompanyIdAndCode(companyId, "5100")
                            .or(() -> accountRepository.findByCompanyIdAndCode(companyId, "5000"))
                            .map(Account::getId)
                            .orElseThrow(() -> new BusinessException("COGS_ACCOUNT_NOT_CONFIGURED",
                                    "No COGS account configured for item " + item.getSku()));
                }
                Long invAcc = item.getInventoryAccountId();
                if (invAcc == null) {
                    invAcc = accountRepository.findByCompanyIdAndCode(companyId, "1300")
                            .map(Account::getId)
                            .orElseThrow(() -> new BusinessException("INVENTORY_ACCOUNT_NOT_CONFIGURED",
                                    "No Inventory account configured for item " + item.getSku()));
                }

                journalLines.add(new JournalLineRequest(
                        cogsAcc, null, "COGS - " + dn.getDeliveryNo(), cogsVal, BigDecimal.ZERO, null, null));
                journalLines.add(new JournalLineRequest(
                        invAcc, null, "Inventory Issue - " + dn.getDeliveryNo(), BigDecimal.ZERO, cogsVal, null, null));
            }
        }

        if (!journalLines.isEmpty()) {
            SourceDocumentPostingRequest postReq = new SourceDocumentPostingRequest(
                    JournalSourceType.DELIVERY_NOTE,
                    dn.getId(),
                    dn.getDeliveryDate(),
                    dn.getDeliveryNo(),
                    "Delivery Note Dispatch " + dn.getDeliveryNo(),
                    company.getBaseCurrency(),
                    BigDecimal.ONE,
                    journalLines
            );
            JournalEntryDto je = postingService.postDocument(postReq);
            dn.setJournalEntryId(je.id());
        }

        dn.setStatus(DeliveryNoteStatus.DISPATCHED);
        DeliveryNote saved = deliveryNoteRepository.save(dn);

        if (createBackorder && !backorderLines.isEmpty()) {
            DeliveryNote backorder = new DeliveryNote();
            backorder.setCompanyId(companyId);
            backorder.setDeliveryNo(numberSeriesService.generateNextNumber(companyId, DocType.DELIVERY_NOTE));
            backorder.setQuotationId(dn.getQuotationId());
            backorder.setParentDeliveryNoteId(dn.getId());
            backorder.setCustomerId(dn.getCustomerId());
            backorder.setWarehouseId(dn.getWarehouseId());
            backorder.setDeliveryDate(dn.getDeliveryDate());
            backorder.setStatus(DeliveryNoteStatus.DRAFT);
            backorder.setShippingAddress(dn.getShippingAddress());
            backorder.setNotes("Backorder from " + dn.getDeliveryNo());
            short boLineNo = 1;
            for (DeliveryNoteLine boLine : backorderLines) {
                boLine.setLineNo(boLineNo++);
                backorder.addLine(boLine);
            }
            deliveryNoteRepository.save(backorder);
        }

        return mapToDto(saved);
    }

    private Map<Long, BigDecimal> computeAlreadyAllocatedByQuotationLine(
            Long companyId,
            Long quotationId,
            Long excludeDeliveryNoteId) {
        Map<Long, BigDecimal> totals = new java.util.HashMap<>();
        List<DeliveryNote> existing = deliveryNoteRepository.findByCompanyIdAndQuotationId(companyId, quotationId);
        if (existing == null) return totals;
        for (DeliveryNote other : existing) {
            if (other.getStatus() == DeliveryNoteStatus.VOID) continue;
            if (excludeDeliveryNoteId != null && excludeDeliveryNoteId.equals(other.getId())) continue;
            for (DeliveryNoteLine ol : other.getLines()) {
                if (ol.getQuotationLineId() != null && ol.getQuantity() != null) {
                    totals.merge(ol.getQuotationLineId(), ol.getQuantity(), BigDecimal::add);
                }
            }
        }
        return totals;
    }

    private void validateRequestLinesAgainstQuotation(
            Long companyId,
            Long quotationId,
            Long currentDeliveryNoteId,
            List<DeliveryNoteLineRequest> lines) {
        Quotation q = quotationRepository.findByCompanyIdAndId(companyId, quotationId)
                .orElseThrow(() -> new BusinessException("QUOTATION_NOT_FOUND",
                        "Quotation not found with id: " + quotationId));
        Map<Long, QuotationLine> qlById = q.getLines().stream()
                .filter(ql -> ql.getId() != null)
                .collect(Collectors.toMap(QuotationLine::getId, Function.identity(), (a, b) -> a));
        Map<Long, BigDecimal> alreadyAllocated = computeAlreadyAllocatedByQuotationLine(companyId, quotationId, currentDeliveryNoteId);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("DELIVERY_NOTE_INVALID_QUANTITY",
                    "Delivery note must contain at least one line.");
        }
        for (DeliveryNoteLineRequest line : lines) {
            validateSingleLineAgainstQuotation(line.quotationLineId(), line.itemId(), line.quantity(), qlById, alreadyAllocated, seen);
        }
    }

    private void validateDeliveryLinesAgainstQuotation(
            List<DeliveryNoteLine> lines,
            Map<Long, QuotationLine> qlById,
            Map<Long, BigDecimal> alreadyAllocated) {
        java.util.Set<Long> seen = new java.util.HashSet<>();
        if (lines == null || lines.isEmpty()) {
            throw new BusinessException("DELIVERY_NOTE_INVALID_QUANTITY",
                    "Delivery note must contain at least one line.");
        }
        for (DeliveryNoteLine line : lines) {
            validateSingleLineAgainstQuotation(line.getQuotationLineId(), line.getItemId(), line.getQuantity(), qlById, alreadyAllocated, seen);
        }
    }

    private void validateSingleLineAgainstQuotation(
            Long quotationLineId,
            Long itemId,
            BigDecimal quantity,
            Map<Long, QuotationLine> qlById,
            Map<Long, BigDecimal> alreadyAllocated,
            java.util.Set<Long> seen) {
        if (quotationLineId == null || !qlById.containsKey(quotationLineId)) {
            throw new BusinessException("DELIVERY_NOTE_LINE_NOT_IN_QUOTATION",
                    "Every delivery note line must reference a valid line on the linked quotation.");
        }
        if (!seen.add(quotationLineId)) {
            throw new BusinessException("DELIVERY_NOTE_DUPLICATE_LINE",
                    "Duplicate quotation line on delivery note is not allowed.");
        }
        QuotationLine ql = qlById.get(quotationLineId);
        if (!java.util.Objects.equals(itemId, ql.getItemId())) {
            throw new BusinessException("DELIVERY_NOTE_LINE_NOT_IN_QUOTATION",
                    "Delivery note line item does not match the linked quotation line.");
        }
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("DELIVERY_NOTE_INVALID_QUANTITY",
                    "Delivery note line quantity must be greater than zero.");
        }
        if (ql.getQuantity() != null) {
            BigDecimal used = alreadyAllocated.getOrDefault(quotationLineId, BigDecimal.ZERO);
            BigDecimal remaining = ql.getQuantity().subtract(used);
            if (quantity.compareTo(remaining) > 0) {
                throw new BusinessException("DELIVERY_NOTE_QTY_EXCEEDS_QUOTATION",
                        "Delivery note quantity (" + quantity + ") cannot exceed remaining quoted quantity (" + remaining + ").");
            }
        }
    }

    @Override
    public ConvertToInvoiceResponse convertToInvoice(Long id) {
        return convertToInvoice(id, null, null, null);
    }

    @Override
    public ConvertToInvoiceResponse convertToInvoice(Long id, LocalDate invoiceDate) {
        return convertToInvoice(id, invoiceDate, null, null);
    }

    @Override
    public ConvertToInvoiceResponse convertToInvoice(Long id, LocalDate invoiceDate, LocalDate dueDate, String notes) {
        Long companyId = CurrentUser.getCompanyId();
        DeliveryNote dn = deliveryNoteRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("DELIVERY_NOTE_NOT_FOUND", "Delivery note not found with id: " + id));

        if (dn.getInvoiceId() != null) {
            Invoice existing = invoiceRepository.findByCompanyIdAndId(companyId, dn.getInvoiceId()).orElse(null);
            Quotation q = dn.getQuotationId() != null
                    ? quotationRepository.findByCompanyIdAndId(companyId, dn.getQuotationId()).orElse(null)
                    : null;
            return new ConvertToInvoiceResponse(
                    dn.getQuotationId(),
                    q != null ? q.getQuotationNo() : dn.getDeliveryNo(),
                    dn.getInvoiceId(),
                    existing != null ? existing.getInvoiceNo() : null,
                    q != null ? q.getStatus() : QuotationStatus.INVOICED
            );
        }

        if (dn.getStatus() != DeliveryNoteStatus.DISPATCHED) {
            throw new BusinessException("DELIVERY_NOTE_NOT_DISPATCHED",
                    "Delivery note must be DISPATCHED before converting to a Sales Invoice");
        }

        Quotation quotation = dn.getQuotationId() != null
                ? quotationRepository.findByCompanyIdAndId(companyId, dn.getQuotationId()).orElse(null)
                : null;
        Map<Long, QuotationLine> qlById = quotation != null
                ? quotation.getLines().stream().collect(Collectors.toMap(QuotationLine::getId, Function.identity()))
                : Map.of();

        Account defaultIncome = accountRepository.findByCompanyIdAndCode(companyId, "4100")
                .orElseGet(() -> accountRepository.findByCompanyIdOrderByCodeAsc(companyId).stream()
                        .filter(a -> AccountType.INCOME == a.getAccountType())
                        .findFirst()
                        .orElseThrow(() -> new BusinessException("INCOME_ACCOUNT_NOT_FOUND", "No income account configured")));

        List<InvoiceLineRequest> invoiceLines = new ArrayList<>();
        for (DeliveryNoteLine dnl : dn.getLines()) {
            QuotationLine ql = dnl.getQuotationLineId() != null ? qlById.get(dnl.getQuotationLineId()) : null;
            Long accountId = defaultIncome.getId();
            if (dnl.getItemId() != null) {
                Item item = itemRepository.findByCompanyIdAndId(companyId, dnl.getItemId()).orElse(null);
                if (item != null && item.getIncomeAccountId() != null) {
                    accountId = item.getIncomeAccountId();
                }
            }
            invoiceLines.add(new InvoiceLineRequest(
                    dnl.getLineNo(),
                    dnl.getItemId(),
                    dnl.getDescription(),
                    dnl.getQuantity(),
                    ql != null ? ql.getUnitPrice() : BigDecimal.ZERO,
                    ql != null ? ql.getDiscountPct() : BigDecimal.ZERO,
                    ql != null ? ql.getTaxRateId() : null,
                    accountId,
                    dnl.getWarehouseId() != null ? dnl.getWarehouseId() : dn.getWarehouseId(),
                    null
            ));
        }

        LocalDate effectiveInvoiceDate = invoiceDate != null ? invoiceDate : LocalDate.now();
        String effectiveNotes = (notes != null && !notes.isBlank())
                ? notes.trim()
                : (dn.getNotes() != null && !dn.getNotes().isBlank()
                    ? dn.getNotes().trim()
                    : "Converted from Delivery Note " + dn.getDeliveryNo());
        InvoiceRequest invoiceRequest = new InvoiceRequest(
                InvoiceDocType.INVOICE,
                dn.getCustomerId(),
                effectiveInvoiceDate,
                dueDate,
                quotation != null ? quotation.getCurrencyCode() : null,
                null,
                effectiveNotes,
                dn.getQuotationId(),
                null,
                invoiceLines,
                null,
                null,
                null,
                null,
                null,
                dn.getId()
        );

        InvoiceDto invoiceDto = invoiceService.createInvoice(invoiceRequest);
        dn.setStatus(DeliveryNoteStatus.INVOICED);
        dn.setInvoiceId(invoiceDto.id());
        deliveryNoteRepository.save(dn);

        if (quotation != null) {
            quotation.setStatus(QuotationStatus.INVOICED);
            quotation.setInvoiceId(invoiceDto.id());
            quotationRepository.save(quotation);
        }

        return new ConvertToInvoiceResponse(
                dn.getQuotationId(),
                quotation != null ? quotation.getQuotationNo() : dn.getDeliveryNo(),
                invoiceDto.id(),
                invoiceDto.invoiceNo(),
                QuotationStatus.INVOICED
        );
    }

    @Override
    public DeliveryNoteDto voidDeliveryNote(Long id, String reason) {
        Long companyId = CurrentUser.getCompanyId();
        DeliveryNote dn = deliveryNoteRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("DELIVERY_NOTE_NOT_FOUND", "Delivery note not found with id: " + id));

        if (dn.getStatus() == DeliveryNoteStatus.INVOICED) {
            throw new BusinessException("CANNOT_VOID_INVOICED_DN", "Cannot void a delivery note that has already been invoiced");
        }
        if (dn.getStatus() == DeliveryNoteStatus.VOID) {
            throw new BusinessException("ALREADY_VOID", "Delivery note is already void");
        }

        if (dn.getStatus() == DeliveryNoteStatus.DISPATCHED) {
            if (dn.getJournalEntryId() != null) {
                postingService.reverseJournalEntry(dn.getJournalEntryId(),
                        "Voiding Delivery Note " + dn.getDeliveryNo() + (reason != null ? ": " + reason : ""));
            }
            for (DeliveryNoteLine line : dn.getLines()) {
                if (line.getItemId() == null) continue;
                Item item = itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).orElse(null);
                if (item != null && item.getItemType() == ItemType.INVENTORY) {
                    Long whId = line.getWarehouseId() != null ? line.getWarehouseId() : dn.getWarehouseId();
                    if (whId != null) {
                        BigDecimal cost = line.getUnitCost() != null ? line.getUnitCost() : BigDecimal.ZERO;
                        stockService.receiveStock(
                                companyId, item.getId(), whId, line.getQuantity(), cost,
                                MovementType.SALE_RETURN, StockSourceType.DELIVERY_NOTE, dn.getId(), line.getId(), null, dn.getDeliveryDate());
                    }
                }
            }
        }

        dn.setStatus(DeliveryNoteStatus.VOID);
        return mapToDto(deliveryNoteRepository.save(dn));
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] generateDeliveryNotePdf(Long id) {
        Long companyId = CurrentUser.getCompanyId();
        DeliveryNote dn = deliveryNoteRepository.findByCompanyIdAndId(companyId, id)
                .orElseThrow(() -> new BusinessException("DELIVERY_NOTE_NOT_FOUND", "Delivery note not found with id: " + id));
        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found"));
        Customer customer = customerRepository.findByCompanyIdAndId(companyId, dn.getCustomerId()).orElse(null);

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 36, 36, 36, 46);
            PdfWriter writer = PdfWriter.getInstance(document, baos);
            writer.setPageEvent(new PdfCellRenderers.FinLedgerPageFooterEvent(
                    company.getLegalName(), "DELIVERY NOTE #" + dn.getDeliveryNo()));
            document.open();

            PdfBrandingHeaderBuilder.addCenteredLogoHeader(
                    document,
                    company,
                    fileStorageService
            );

            PdfBillingHelper.addBilingualTitleBanner(document, "DELIVERY NOTE", dn.getDeliveryNo(), "إشعار تسليم");

            String customerDisplay = customer != null
                    ? customer.getName() + (customer.getCode() != null ? " (" + customer.getCode() + ")" : "")
                    : "#" + dn.getCustomerId();
            List<PdfBillingHelper.BilingualMetaRow> deliverToRows = new ArrayList<>();
            deliverToRows.add(new PdfBillingHelper.BilingualMetaRow("Customer", "العميل", customerDisplay));
            if (customer != null && customer.getTrn() != null && !customer.getTrn().isBlank()) {
                deliverToRows.add(new PdfBillingHelper.BilingualMetaRow("VAT Number", "الرقم الضريبي", customer.getTrn()));
            }
            String shipAddr = (dn.getShippingAddress() != null && !dn.getShippingAddress().isBlank())
                    ? dn.getShippingAddress()
                    : (customer != null ? customer.getBillingAddress() : null);
            if (shipAddr != null && !shipAddr.isBlank()) {
                deliverToRows.add(new PdfBillingHelper.BilingualMetaRow("Address", "العنوان", shipAddr));
            }
            if (customer != null && customer.getPhone() != null && !customer.getPhone().isBlank()) {
                deliverToRows.add(new PdfBillingHelper.BilingualMetaRow("Phone", "الهاتف", customer.getPhone()));
            }

            List<PdfBillingHelper.BilingualMetaRow> metaRows = List.of(
                    new PdfBillingHelper.BilingualMetaRow("Delivery Date", "تاريخ التسليم", FinLedgerPdfTheme.fmtDate(dn.getDeliveryDate())),
                    new PdfBillingHelper.BilingualMetaRow("Status", "الحالة", dn.getStatus().name()),
                    new PdfBillingHelper.BilingualMetaRow("Driver", "السائق", dn.getDriverName() != null && !dn.getDriverName().isBlank() ? dn.getDriverName() : "-"),
                    new PdfBillingHelper.BilingualMetaRow("Vehicle #", "رقم المركبة", dn.getVehicleNo() != null && !dn.getVehicleNo().isBlank() ? dn.getVehicleNo() : "-")
            );
            PdfBillingHelper.addBilingualTwoColumnMetaCards(
                    document, "DELIVER TO", "التسليم إلى", deliverToRows, "DELIVERY DETAILS", "تفاصيل التسليم", metaRows);

            PdfPTable table = new PdfPTable(5);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{5f, 15f, 28f, 34f, 18f});
            table.setHeaderRows(1);
            PdfBillingHelper.addZatcaLineTableHeaders(
                    table,
                    new String[]{"#", "SKU", "ITEM", "DESCRIPTION", "DELIVERED QTY"},
                    new String[]{"", "رمز الصنف", "الصنف", "الوصف", "الكمية المسلمة"},
                    new int[]{Element.ALIGN_CENTER, Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_RIGHT}
            );
            int rowIdx = 0;
            for (DeliveryNoteLine line : dn.getLines()) {
                boolean shaded = (rowIdx++ % 2 == 1);
                Item item = line.getItemId() != null ? itemRepository.findByCompanyIdAndId(companyId, line.getItemId()).orElse(null) : null;
                String itemNameEn = item != null && item.getName() != null && !item.getName().isBlank()
                        ? item.getName()
                        : line.getDescription();
                String itemNameAr = item != null ? item.getNameAr() : null;
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(String.valueOf(line.getLineNo()), FinLedgerPdfTheme.FONT_META, Element.ALIGN_CENTER, shaded));
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(item != null ? item.getSku() : "-", FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_LEFT, shaded));
                table.addCell(PdfBillingHelper.zatcaBilingualItemCell(itemNameEn, itemNameAr, shaded));
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(line.getDescription(), FinLedgerPdfTheme.FONT_BODY, Element.ALIGN_LEFT, shaded));
                table.addCell(PdfBillingHelper.zatcaGridBodyCell(
                        FinLedgerPdfTheme.fmtQty(line.getQuantity()) + (item != null && item.getUnit() != null ? " " + item.getUnit() : ""),
                        FinLedgerPdfTheme.FONT_BODY_BOLD, Element.ALIGN_RIGHT, shaded));
            }
            document.add(table);

            PdfBillingHelper.addBilingualNotesBox(document, "NOTES", "الملاحظات", dn.getNotes());

            document.close();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new BusinessException("PDF_ERROR", "Failed to generate Delivery Note PDF: " + e.getMessage());
        }
    }

    private DeliveryNoteDto mapToDto(DeliveryNote dn) {
        Customer cust = customerRepository.findByCompanyIdAndId(dn.getCompanyId(), dn.getCustomerId()).orElse(null);
        Quotation quote = dn.getQuotationId() != null
                ? quotationRepository.findByCompanyIdAndId(dn.getCompanyId(), dn.getQuotationId()).orElse(null) : null;
        Warehouse wh = dn.getWarehouseId() != null
                ? warehouseRepository.findByCompanyIdAndId(dn.getCompanyId(), dn.getWarehouseId()).orElse(null) : null;
        Invoice inv = dn.getInvoiceId() != null
                ? invoiceRepository.findByCompanyIdAndId(dn.getCompanyId(), dn.getInvoiceId()).orElse(null) : null;

        Map<Long, BigDecimal> alreadyAllocated = (quote != null && dn.getQuotationId() != null)
                ? computeAlreadyAllocatedByQuotationLine(dn.getCompanyId(), dn.getQuotationId(), dn.getId())
                : Map.of();
        Map<Long, BigDecimal> quotedQtyByLineId = quote != null
                ? quote.getLines().stream()
                        .filter(ql -> ql.getId() != null)
                        .collect(Collectors.toMap(
                                QuotationLine::getId,
                                ql -> {
                                    BigDecimal used = alreadyAllocated.getOrDefault(ql.getId(), BigDecimal.ZERO);
                                    BigDecimal rem = ql.getQuantity().subtract(used);
                                    return rem.compareTo(BigDecimal.ZERO) > 0 ? rem : BigDecimal.ZERO;
                                },
                                (a, b) -> a))
                : Map.of();

        boolean hasShortage = false;
        boolean checkStock = dn.getStatus() == DeliveryNoteStatus.DRAFT && stockBalanceRepository != null;
        List<DeliveryNoteLineDto> lineDtos = new ArrayList<>();
        for (DeliveryNoteLine l : dn.getLines()) {
            Item item = l.getItemId() != null
                    ? itemRepository.findByCompanyIdAndId(dn.getCompanyId(), l.getItemId()).orElse(null) : null;
            if (checkStock && item != null && item.getItemType() == ItemType.INVENTORY && l.getQuantity() != null) {
                Long whId = l.getWarehouseId() != null ? l.getWarehouseId() : dn.getWarehouseId();
                BigDecimal onHand = whId != null
                        ? stockBalanceRepository.findByItemIdAndWarehouseId(item.getId(), whId)
                                .map(StockBalance::getQtyOnHand)
                                .orElse(BigDecimal.ZERO)
                        : BigDecimal.ZERO;
                if (onHand.compareTo(l.getQuantity()) < 0) {
                    hasShortage = true;
                }
            }
            BigDecimal quotedQty = l.getQuotationLineId() != null ? quotedQtyByLineId.get(l.getQuotationLineId()) : null;
            lineDtos.add(new DeliveryNoteLineDto(
                    l.getId(),
                    l.getLineNo(),
                    l.getQuotationLineId(),
                    l.getItemId(),
                    item != null ? item.getSku() : null,
                    item != null ? item.getUnit() : null,
                    l.getDescription(),
                    l.getQuantity(),
                    l.getUnitCost(),
                    l.getWarehouseId(),
                    quotedQty
            ));
        }

        String stockStatus = dn.getStatus() == DeliveryNoteStatus.DRAFT
                ? (hasShortage ? "SHORTAGE" : "READY")
                : null;

        return new DeliveryNoteDto(
                dn.getId(),
                dn.getCompanyId(),
                dn.getDeliveryNo(),
                dn.getQuotationId(),
                quote != null ? quote.getQuotationNo() : null,
                dn.getCustomerId(),
                cust != null ? cust.getName() : null,
                cust != null ? cust.getCode() : null,
                dn.getWarehouseId(),
                wh != null ? wh.getName() : null,
                dn.getDeliveryDate(),
                dn.getStatus(),
                dn.getDriverName(),
                dn.getVehicleNo(),
                dn.getShippingAddress(),
                dn.getNotes(),
                dn.getJournalEntryId(),
                dn.getInvoiceId(),
                inv != null ? inv.getInvoiceNo() : null,
                lineDtos,
                dn.getParentDeliveryNoteId(),
                stockStatus
        );
    }
}

