-- Clear zatca_icv on previously REJECTED attempts so the unique index can be created
-- without disturbing any CLEARED, REPORTED, or WARNING invoice's authoritative ICV.
UPDATE invoices
SET zatca_icv = NULL
WHERE zatca_status = 'REJECTED'
  AND zatca_icv IS NOT NULL;

-- Unique constraints preventing duplicate ZATCA UUID/ICV assignments and double-invoicing of a Delivery Note.
-- MySQL permits multiple NULL values in UNIQUE indexes, so unsubmitted/rejected and non-DN invoices are unaffected.
CREATE UNIQUE INDEX uk_invoices_company_zatca_uuid ON invoices (company_id, zatca_uuid);
CREATE UNIQUE INDEX uk_invoices_company_zatca_icv ON invoices (company_id, zatca_icv);
CREATE UNIQUE INDEX uk_invoices_company_delivery_note ON invoices (company_id, delivery_note_id);
