ALTER TABLE delivery_notes
    ADD COLUMN parent_delivery_note_id BIGINT UNSIGNED NULL AFTER quotation_id,
    ADD CONSTRAINT fk_dn_parent FOREIGN KEY (parent_delivery_note_id) REFERENCES delivery_notes(id);

CREATE INDEX idx_dn_parent ON delivery_notes(company_id, parent_delivery_note_id);
