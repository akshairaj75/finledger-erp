CREATE TABLE credit_note_refunds (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    company_id BIGINT UNSIGNED NOT NULL,
    credit_note_id BIGINT UNSIGNED NOT NULL,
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
    CONSTRAINT fk_cn_refund_credit_note FOREIGN KEY (credit_note_id) REFERENCES invoices(id),
    CONSTRAINT fk_cn_refund_bank FOREIGN KEY (bank_account_id) REFERENCES bank_accounts(id),
    CONSTRAINT fk_cn_refund_je FOREIGN KEY (journal_entry_id) REFERENCES journal_entries(id)
);

CREATE INDEX idx_cn_refunds_company_cn ON credit_note_refunds(company_id, credit_note_id);
