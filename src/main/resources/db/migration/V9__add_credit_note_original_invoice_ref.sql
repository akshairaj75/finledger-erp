ALTER TABLE invoices
    ADD COLUMN original_invoice_id BIGINT NULL,
    ADD COLUMN original_invoice_no VARCHAR(30) NULL,
    ADD COLUMN return_reason VARCHAR(500) NULL,
    ADD COLUMN restock_inventory BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE invoice_lines
    ADD COLUMN original_invoice_line_id BIGINT NULL;

CREATE INDEX idx_invoices_original_invoice_id ON invoices(original_invoice_id);
CREATE INDEX idx_invoice_lines_original_line_id ON invoice_lines(original_invoice_line_id);
