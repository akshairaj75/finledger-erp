package com.backend.finledger.sales.entity;

import com.backend.finledger.common.BaseEntity;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "delivery_notes", uniqueConstraints = {
        @UniqueConstraint(name = "uk_dn_no", columnNames = {"company_id", "delivery_no"})
})
public class DeliveryNote extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "delivery_no", length = 30, nullable = false)
    private String deliveryNo;

    @Column(name = "quotation_id")
    private Long quotationId;

    @Column(name = "parent_delivery_note_id")
    private Long parentDeliveryNoteId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "warehouse_id")
    private Long warehouseId;

    @Column(name = "delivery_date", nullable = false)
    private LocalDate deliveryDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private DeliveryNoteStatus status = DeliveryNoteStatus.DRAFT;

    @Column(name = "driver_name", length = 120)
    private String driverName;

    @Column(name = "vehicle_no", length = 60)
    private String vehicleNo;

    @Column(name = "shipping_address", length = 500)
    private String shippingAddress;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    @Column(name = "invoice_id")
    private Long invoiceId;

    @OneToMany(mappedBy = "deliveryNote", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo ASC")
    private List<DeliveryNoteLine> lines = new ArrayList<>();

    public void addLine(DeliveryNoteLine line) {
        line.setDeliveryNote(this);
        this.lines.add(line);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }

    public String getDeliveryNo() { return deliveryNo; }
    public void setDeliveryNo(String deliveryNo) { this.deliveryNo = deliveryNo; }

    public Long getQuotationId() { return quotationId; }
    public void setQuotationId(Long quotationId) { this.quotationId = quotationId; }

    public Long getParentDeliveryNoteId() { return parentDeliveryNoteId; }
    public void setParentDeliveryNoteId(Long parentDeliveryNoteId) { this.parentDeliveryNoteId = parentDeliveryNoteId; }

    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }

    public Long getWarehouseId() { return warehouseId; }
    public void setWarehouseId(Long warehouseId) { this.warehouseId = warehouseId; }

    public LocalDate getDeliveryDate() { return deliveryDate; }
    public void setDeliveryDate(LocalDate deliveryDate) { this.deliveryDate = deliveryDate; }

    public DeliveryNoteStatus getStatus() { return status; }
    public void setStatus(DeliveryNoteStatus status) { this.status = status; }

    public String getDriverName() { return driverName; }
    public void setDriverName(String driverName) { this.driverName = driverName; }

    public String getVehicleNo() { return vehicleNo; }
    public void setVehicleNo(String vehicleNo) { this.vehicleNo = vehicleNo; }

    public String getShippingAddress() { return shippingAddress; }
    public void setShippingAddress(String shippingAddress) { this.shippingAddress = shippingAddress; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public Long getJournalEntryId() { return journalEntryId; }
    public void setJournalEntryId(Long journalEntryId) { this.journalEntryId = journalEntryId; }

    public Long getInvoiceId() { return invoiceId; }
    public void setInvoiceId(Long invoiceId) { this.invoiceId = invoiceId; }

    public List<DeliveryNoteLine> getLines() { return lines; }
    public void setLines(List<DeliveryNoteLine> lines) { this.lines = lines; }
}

