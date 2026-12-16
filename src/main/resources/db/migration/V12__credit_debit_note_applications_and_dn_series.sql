ALTER TABLE number_series
    MODIFY COLUMN doc_type ENUM(
        'JOURNAL','INVOICE','BILL','RECEIPT','PAYMENT',
        'CREDIT_NOTE','DEBIT_NOTE','QUOTATION','LEAD','OPPORTUNITY',
        'EXPENSE','ADJUSTMENT','TRANSFER'
    ) NOT NULL;

CREATE TABLE credit_note_applications (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    company_id BIGINT UNSIGNED NOT NULL,
    credit_note_id BIGINT UNSIGNED NOT NULL,
    invoice_id BIGINT UNSIGNED NOT NULL,
    applied_date DATE NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    notes VARCHAR(500) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by BIGINT UNSIGNED NULL,
    updated_at TIMESTAMP NULL,
    updated_by BIGINT UNSIGNED NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_cn_app_cn FOREIGN KEY (credit_note_id) REFERENCES invoices(id),
    CONSTRAINT fk_cn_app_inv FOREIGN KEY (invoice_id) REFERENCES invoices(id)
);

CREATE INDEX idx_cn_app_company_cn ON credit_note_applications(company_id, credit_note_id);
CREATE INDEX idx_cn_app_company_inv ON credit_note_applications(company_id, invoice_id);

CREATE TABLE debit_note_applications (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    company_id BIGINT UNSIGNED NOT NULL,
    debit_note_id BIGINT UNSIGNED NOT NULL,
    bill_id BIGINT UNSIGNED NOT NULL,
    applied_date DATE NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    notes VARCHAR(500) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by BIGINT UNSIGNED NULL,
    updated_at TIMESTAMP NULL,
    updated_by BIGINT UNSIGNED NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_dn_app_dn FOREIGN KEY (debit_note_id) REFERENCES bills(id),
    CONSTRAINT fk_dn_app_bill FOREIGN KEY (bill_id) REFERENCES bills(id)
);

CREATE INDEX idx_dn_app_company_dn ON debit_note_applications(company_id, debit_note_id);
CREATE INDEX idx_dn_app_company_bill ON debit_note_applications(company_id, bill_id);
