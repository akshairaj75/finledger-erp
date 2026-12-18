package com.backend.finledger.sales.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "delivery_note_lines")
public class DeliveryNoteLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "delivery_note_id", nullable = false)
    private DeliveryNote deliveryNote;

    @Column(name = "line_no", nullable = false)
    private Short lineNo;

    @Column(name = "quotation_line_id")
    private Long quotationLineId;

    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "description", length = 500, nullable = false)
    private String description;

    @Column(name = "quantity", precision = 18, scale = 4, nullable = false)
    private BigDecimal quantity;

    @Column(name = "unit_cost", precision = 18, scale = 4, nullable = false)
    private BigDecimal unitCost = BigDecimal.ZERO;

    @Column(name = "warehouse_id")
    private Long warehouseId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public DeliveryNote getDeliveryNote() { return deliveryNote; }
    public void setDeliveryNote(DeliveryNote deliveryNote) { this.deliveryNote = deliveryNote; }

    public Short getLineNo() { return lineNo; }
    public void setLineNo(Short lineNo) { this.lineNo = lineNo; }

    public Long getQuotationLineId() { return quotationLineId; }
    public void setQuotationLineId(Long quotationLineId) { this.quotationLineId = quotationLineId; }

    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }

    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }

    public Long getWarehouseId() { return warehouseId; }
    public void setWarehouseId(Long warehouseId) { this.warehouseId = warehouseId; }
}

