ALTER TABLE number_series
    MODIFY COLUMN doc_type ENUM(
        'JOURNAL','INVOICE','BILL','RECEIPT','PAYMENT',
        'CREDIT_NOTE','DEBIT_NOTE','QUOTATION','LEAD','OPPORTUNITY',
        'EXPENSE','ADJUSTMENT','TRANSFER','DELIVERY_NOTE'
    ) NOT NULL;

ALTER TABLE journal_entries
    MODIFY COLUMN source_type ENUM(
        'MANUAL','INVOICE','BILL','RECEIPT','PAYMENT','CREDIT_NOTE',
        'EXPENSE','REIMBURSEMENT','STOCK_ADJUSTMENT','STOCK_TRANSFER',
        'OPENING','CLOSING','DELIVERY_NOTE'
    ) NOT NULL DEFAULT 'MANUAL';

ALTER TABLE stock_movements
    MODIFY COLUMN source_type ENUM(
        'INVOICE','BILL','ADJUSTMENT','TRANSFER','OPENING','DELIVERY_NOTE'
    ) NOT NULL;

CREATE TABLE delivery_notes (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    company_id BIGINT UNSIGNED NOT NULL,
    delivery_no VARCHAR(30) NOT NULL,
    quotation_id BIGINT UNSIGNED NULL,
    customer_id BIGINT UNSIGNED NOT NULL,
    warehouse_id BIGINT UNSIGNED NULL,
    delivery_date DATE NOT NULL,
    status ENUM('DRAFT','DISPATCHED','INVOICED','VOID') NOT NULL DEFAULT 'DRAFT',
    driver_name VARCHAR(120) NULL,
    vehicle_no VARCHAR(60) NULL,
    shipping_address VARCHAR(500) NULL,
    notes VARCHAR(1000) NULL,
    journal_entry_id BIGINT UNSIGNED NULL,
    invoice_id BIGINT UNSIGNED NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by BIGINT UNSIGNED NULL,
    updated_at TIMESTAMP NULL,
    updated_by BIGINT UNSIGNED NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_dn_no (company_id, delivery_no),
    CONSTRAINT fk_dn_company FOREIGN KEY (company_id) REFERENCES companies(id),
    CONSTRAINT fk_dn_quotation FOREIGN KEY (quotation_id) REFERENCES quotations(id),
    CONSTRAINT fk_dn_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
    CONSTRAINT fk_dn_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id),
    CONSTRAINT fk_dn_je FOREIGN KEY (journal_entry_id) REFERENCES journal_entries(id),
    CONSTRAINT fk_dn_invoice FOREIGN KEY (invoice_id) REFERENCES invoices(id)
);

CREATE INDEX idx_dn_company_status ON delivery_notes(company_id, status);
CREATE INDEX idx_dn_quotation ON delivery_notes(company_id, quotation_id);

CREATE TABLE delivery_note_lines (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    delivery_note_id BIGINT UNSIGNED NOT NULL,
    line_no SMALLINT NOT NULL,
    quotation_line_id BIGINT UNSIGNED NULL,
    item_id BIGINT UNSIGNED NULL,
    description VARCHAR(500) NOT NULL,
    quantity DECIMAL(18,4) NOT NULL,
    unit_cost DECIMAL(18,4) NOT NULL DEFAULT 0.0000,
    warehouse_id BIGINT UNSIGNED NULL,
    CONSTRAINT fk_dnl_dn FOREIGN KEY (delivery_note_id) REFERENCES delivery_notes(id) ON DELETE CASCADE,
    CONSTRAINT fk_dnl_item FOREIGN KEY (item_id) REFERENCES items(id),
    CONSTRAINT fk_dnl_wh FOREIGN KEY (warehouse_id) REFERENCES warehouses(id)
);

CREATE INDEX idx_dnl_dn ON delivery_note_lines(delivery_note_id);

ALTER TABLE invoices
    ADD COLUMN delivery_note_id BIGINT UNSIGNED NULL AFTER quotation_id,
    ADD CONSTRAINT fk_invoices_delivery_note FOREIGN KEY (delivery_note_id) REFERENCES delivery_notes(id);

INSERT INTO number_series (company_id, doc_type, prefix, next_number, padding)
SELECT id, 'DELIVERY_NOTE', 'DLV-', 1, 4
FROM companies c
WHERE NOT EXISTS (
    SELECT 1 FROM number_series ns WHERE ns.company_id = c.id AND ns.doc_type = 'DELIVERY_NOTE'
);

