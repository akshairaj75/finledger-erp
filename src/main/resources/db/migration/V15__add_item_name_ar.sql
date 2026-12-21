ALTER TABLE items
    ADD COLUMN name_ar VARCHAR(150) NULL AFTER name;

UPDATE items
SET name_ar = name
WHERE name_ar IS NULL;

ALTER TABLE items
    MODIFY COLUMN name_ar VARCHAR(150) NOT NULL;
