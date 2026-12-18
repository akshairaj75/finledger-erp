package com.backend.finledger.sales.entity;

import com.backend.finledger.common.BaseEntity;
import com.backend.finledger.zatca.entity.ZatcaStatus;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "invoices", uniqueConstraints = {
    @UniqueConstraint(name = "uk_inv_no", columnNames = {"company_id", "invoice_no"})
})
public class Invoice extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "invoice_no", length = 30, nullable = false)
    private String invoiceNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "doc_type", length = 20, nullable = false)
    private InvoiceDocType docType = InvoiceDocType.INVOICE;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "invoice_date", nullable = false)
    private LocalDate invoiceDate;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "currency_code", length = 3, nullable = false)
    private String currencyCode;

    @Column(name = "exchange_rate", precision = 18, scale = 6, nullable = false)
    private BigDecimal exchangeRate = BigDecimal.ONE.setScale(6);

    @Column(name = "subtotal", precision = 18, scale = 2, nullable = false)
    private BigDecimal subtotal = BigDecimal.ZERO.setScale(2);

    @Column(name = "discount_total", precision = 18, scale = 2, nullable = false)
    private BigDecimal discountTotal = BigDecimal.ZERO.setScale(2);

    @Column(name = "tax_total", precision = 18, scale = 2, nullable = false)
    private BigDecimal taxTotal = BigDecimal.ZERO.setScale(2);

    @Column(name = "total", precision = 18, scale = 2, nullable = false)
    private BigDecimal total = BigDecimal.ZERO.setScale(2);

    @Column(name = "amount_paid", precision = 18, scale = 2, nullable = false)
    private BigDecimal amountPaid = BigDecimal.ZERO.setScale(2);

    @Column(name = "balance_due", precision = 18, scale = 2, nullable = false)
    private BigDecimal balanceDue = BigDecimal.ZERO.setScale(2);

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private InvoiceStatus status = InvoiceStatus.DRAFT;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "quotation_id")
    private Long quotationId;

    @Column(name = "delivery_note_id")
    private Long deliveryNoteId;

    @Column(name = "salesperson_user_id")
    private Long salespersonUserId;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    @Column(name = "original_invoice_id")
    private Long originalInvoiceId;

    @Column(name = "original_invoice_no", length = 30)
    private String originalInvoiceNo;

    @Column(name = "return_reason", length = 500)
    private String returnReason;

    @Column(name = "restock_inventory", nullable = false)
    private Boolean restockInventory = Boolean.TRUE;

    @Enumerated(EnumType.STRING)
    @Column(name = "zatca_invoice_type", length = 20)
    private ZatcaInvoiceType zatcaInvoiceType;

    @Column(name = "zatca_uuid", length = 36)
    private String zatcaUuid;

    @Column(name = "zatca_icv")
    private Long zatcaIcv;

    @Column(name = "zatca_hash", columnDefinition = "TEXT")
    private String zatcaHash;

    @Column(name = "zatca_prev_hash", columnDefinition = "TEXT")
    private String zatcaPrevHash;

    @Column(name = "zatca_qr_code", columnDefinition = "TEXT")
    private String zatcaQrCode;

    @Column(name = "zatca_signed_xml", columnDefinition = "MEDIUMTEXT")
    private String zatcaSignedXml;

    @Enumerated(EnumType.STRING)
    @Column(name = "zatca_status", length = 30, nullable = false)
    private ZatcaStatus zatcaStatus = ZatcaStatus.NOT_SUBMITTED;

    @Column(name = "zatca_error", columnDefinition = "TEXT")
    private String zatcaError;

    @Column(name = "zatca_submitted_at")
    private Instant zatcaSubmittedAt;

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo ASC")
    private List<InvoiceLine> lines = new ArrayList<>();

    public Invoice() {}

    public void addLine(InvoiceLine line) {
        lines.add(line);
        line.setInvoice(this);
    }

    public void removeLine(InvoiceLine line) {
        lines.remove(line);
        line.setInvoice(null);
    }

    public void clearLines() {
        for (InvoiceLine line : lines) {
            line.setInvoice(null);
        }
        lines.clear();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getCompanyId() {
        return companyId;
    }

    public void setCompanyId(Long companyId) {
        this.companyId = companyId;
    }

    public String getInvoiceNo() {
        return invoiceNo;
    }

    public void setInvoiceNo(String invoiceNo) {
        this.invoiceNo = invoiceNo;
    }

    public InvoiceDocType getDocType() {
        return docType;
    }

    public void setDocType(InvoiceDocType docType) {
        this.docType = docType;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public LocalDate getInvoiceDate() {
        return invoiceDate;
    }

    public void setInvoiceDate(LocalDate invoiceDate) {
        this.invoiceDate = invoiceDate;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public void setCurrencyCode(String currencyCode) {
        this.currencyCode = currencyCode;
    }

    public BigDecimal getExchangeRate() {
        return exchangeRate;
    }

    public void setExchangeRate(BigDecimal exchangeRate) {
        this.exchangeRate = exchangeRate;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public void setSubtotal(BigDecimal subtotal) {
        this.subtotal = subtotal;
    }

    public BigDecimal getDiscountTotal() {
        return discountTotal;
    }

    public void setDiscountTotal(BigDecimal discountTotal) {
        this.discountTotal = discountTotal;
    }

    public BigDecimal getTaxTotal() {
        return taxTotal;
    }

    public void setTaxTotal(BigDecimal taxTotal) {
        this.taxTotal = taxTotal;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public void setTotal(BigDecimal total) {
        this.total = total;
    }

    public BigDecimal getAmountPaid() {
        return amountPaid;
    }

    public void setAmountPaid(BigDecimal amountPaid) {
        this.amountPaid = amountPaid;
    }

    public BigDecimal getBalanceDue() {
        return balanceDue;
    }

    public void setBalanceDue(BigDecimal balanceDue) {
        this.balanceDue = balanceDue;
    }

    public InvoiceStatus getStatus() {
        return status;
    }

    public void setStatus(InvoiceStatus status) {
        this.status = status;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Long getQuotationId() {
        return quotationId;
    }

    public void setQuotationId(Long quotationId) {
        this.quotationId = quotationId;
    }

    public Long getDeliveryNoteId() {
        return deliveryNoteId;
    }

    public void setDeliveryNoteId(Long deliveryNoteId) {
        this.deliveryNoteId = deliveryNoteId;
    }

    public Long getSalespersonUserId() {
        return salespersonUserId;
    }

    public void setSalespersonUserId(Long salespersonUserId) {
        this.salespersonUserId = salespersonUserId;
    }

    public Long getJournalEntryId() {
        return journalEntryId;
    }

    public void setJournalEntryId(Long journalEntryId) {
        this.journalEntryId = journalEntryId;
    }

    public List<InvoiceLine> getLines() {
        return lines;
    }

    public void setLines(List<InvoiceLine> lines) {
        this.lines = lines;
    }

    public String getZatcaUuid() {
        return zatcaUuid;
    }

    public void setZatcaUuid(String zatcaUuid) {
        this.zatcaUuid = zatcaUuid;
    }

    public Long getZatcaIcv() {
        return zatcaIcv;
    }

    public void setZatcaIcv(Long zatcaIcv) {
        this.zatcaIcv = zatcaIcv;
    }

    public String getZatcaHash() {
        return zatcaHash;
    }

    public void setZatcaHash(String zatcaHash) {
        this.zatcaHash = zatcaHash;
    }

    public String getZatcaPrevHash() {
        return zatcaPrevHash;
    }

    public void setZatcaPrevHash(String zatcaPrevHash) {
        this.zatcaPrevHash = zatcaPrevHash;
    }

    public String getZatcaQrCode() {
        return zatcaQrCode;
    }

    public void setZatcaQrCode(String zatcaQrCode) {
        this.zatcaQrCode = zatcaQrCode;
    }

    public String getZatcaSignedXml() {
        return zatcaSignedXml;
    }

    public void setZatcaSignedXml(String zatcaSignedXml) {
        this.zatcaSignedXml = zatcaSignedXml;
    }

    public ZatcaStatus getZatcaStatus() {
        return zatcaStatus;
    }

    public void setZatcaStatus(ZatcaStatus zatcaStatus) {
        this.zatcaStatus = zatcaStatus;
    }

    public String getZatcaError() {
        return zatcaError;
    }

    public void setZatcaError(String zatcaError) {
        this.zatcaError = zatcaError;
    }

    public ZatcaInvoiceType getZatcaInvoiceType() {
        return zatcaInvoiceType;
    }

    public void setZatcaInvoiceType(ZatcaInvoiceType zatcaInvoiceType) {
        this.zatcaInvoiceType = zatcaInvoiceType;
    }

    public Instant getZatcaSubmittedAt() {
        return zatcaSubmittedAt;
    }

    public void setZatcaSubmittedAt(Instant zatcaSubmittedAt) {
        this.zatcaSubmittedAt = zatcaSubmittedAt;
    }

    public Long getOriginalInvoiceId() {
        return originalInvoiceId;
    }

    public void setOriginalInvoiceId(Long originalInvoiceId) {
        this.originalInvoiceId = originalInvoiceId;
    }

    public String getOriginalInvoiceNo() {
        return originalInvoiceNo;
    }

    public void setOriginalInvoiceNo(String originalInvoiceNo) {
        this.originalInvoiceNo = originalInvoiceNo;
    }

    public String getReturnReason() {
        return returnReason;
    }

    public void setReturnReason(String returnReason) {
        this.returnReason = returnReason;
    }

    public Boolean getRestockInventory() {
        return restockInventory;
    }

    public void setRestockInventory(Boolean restockInventory) {
        this.restockInventory = restockInventory;
    }
}

