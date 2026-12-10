CREATE TABLE zatca_configs (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    company_id BIGINT UNSIGNED NOT NULL,
    environment VARCHAR(20) NOT NULL DEFAULT 'SANDBOX',
    csr TEXT NULL,
    private_key_encrypted TEXT NULL,
    compliance_csid TEXT NULL,
    compliance_secret TEXT NULL,
    production_csid TEXT NULL,
    production_secret TEXT NULL,
    icv_counter BIGINT NOT NULL DEFAULT 0,
    last_invoice_hash VARCHAR(512) NOT NULL DEFAULT 'NWZlY2ViNjZmZmM4NmYzOGQ5NTI3ODZjNmQ2OTZjNzljMmRiYzIzOWRkNGU5MWI0NjcyOWQ3M2EyN2ZiNTdlOQ==',
    onboarded_at TIMESTAMP(3) NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_zatca_configs_company (company_id),
    CONSTRAINT fk_zatca_configs_company FOREIGN KEY (company_id) REFERENCES companies(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE companies
    ADD COLUMN cr_number VARCHAR(50) NULL,
    ADD COLUMN street_name VARCHAR(255) NULL,
    ADD COLUMN building_number VARCHAR(30) NULL,
    ADD COLUMN district VARCHAR(100) NULL,
    ADD COLUMN city VARCHAR(100) NULL,
    ADD COLUMN postal_code VARCHAR(20) NULL;

ALTER TABLE customers
    ADD COLUMN street_name VARCHAR(255) NULL,
    ADD COLUMN building_number VARCHAR(30) NULL,
    ADD COLUMN district VARCHAR(100) NULL,
    ADD COLUMN city VARCHAR(100) NULL,
    ADD COLUMN postal_code VARCHAR(20) NULL;

ALTER TABLE tax_rates
    ADD COLUMN zatca_exemption_code VARCHAR(20) NULL,
    ADD COLUMN zatca_exemption_reason VARCHAR(255) NULL;

ALTER TABLE invoices
    ADD COLUMN zatca_uuid VARCHAR(36) NULL,
    ADD COLUMN zatca_icv BIGINT NULL,
    ADD COLUMN zatca_hash TEXT NULL,
    ADD COLUMN zatca_prev_hash TEXT NULL,
    ADD COLUMN zatca_qr_code TEXT NULL,
    ADD COLUMN zatca_signed_xml MEDIUMTEXT NULL,
    ADD COLUMN zatca_status VARCHAR(30) NOT NULL DEFAULT 'NOT_SUBMITTED',
    ADD COLUMN zatca_error TEXT NULL,
    ADD COLUMN zatca_submitted_at TIMESTAMP(3) NULL;
