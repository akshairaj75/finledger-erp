ALTER TABLE bills
    ADD COLUMN original_bill_id BIGINT UNSIGNED NULL,
    ADD COLUMN original_bill_no VARCHAR(30) NULL,
    ADD COLUMN return_reason VARCHAR(500) NULL,
    ADD COLUMN return_inventory BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE bill_lines
    ADD COLUMN original_bill_line_id BIGINT UNSIGNED NULL;

CREATE INDEX idx_bills_original_bill_id ON bills(original_bill_id);
CREATE INDEX idx_bill_lines_original_line_id ON bill_lines(original_bill_line_id);

CREATE TABLE debit_note_refunds (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    company_id BIGINT UNSIGNED NOT NULL,
    debit_note_id BIGINT UNSIGNED NOT NULL,
    bank_account_id BIGINT UNSIGNED NOT NULL,
    journal_entry_id BIGINT UNSIGNED NOT NULL,
    refund_date DATE NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    payment_method VARCHAR(30) NOT NULL,
    reference VARCHAR(100) NULL,
    notes VARCHAR(500) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by BIGINT UNSIGNED NULL,
    updated_at TIMESTAMP NULL,
    updated_by BIGINT UNSIGNED NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_dn_refund_debit_note FOREIGN KEY (debit_note_id) REFERENCES bills(id),
    CONSTRAINT fk_dn_refund_bank FOREIGN KEY (bank_account_id) REFERENCES bank_accounts(id),
    CONSTRAINT fk_dn_refund_je FOREIGN KEY (journal_entry_id) REFERENCES journal_entries(id)
);

CREATE INDEX idx_dn_refunds_company_dn ON debit_note_refunds(company_id, debit_note_id);
