ALTER TABLE companies
    ADD COLUMN legal_name_ar VARCHAR(200) NULL AFTER legal_name,
    ADD COLUMN address_ar VARCHAR(500) NULL AFTER address;
