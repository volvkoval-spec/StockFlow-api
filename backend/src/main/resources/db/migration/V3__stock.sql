ALTER TABLE product ADD COLUMN active boolean NOT NULL DEFAULT true,
    ADD CHECK (btrim(sku) <> '' AND btrim(name) <> '');
ALTER TABLE location ADD COLUMN active boolean NOT NULL DEFAULT true,
    ADD CHECK (btrim(code) <> '' AND btrim(name) <> '');
-- Corrections are snapshots linked to the initial operation, never new receipts.
ALTER TABLE operation ADD COLUMN opening_id bigint REFERENCES operation,
    ADD COLUMN previous_qty integer,
    ADD CHECK ((opening_id IS NULL AND previous_qty IS NULL) OR
               (opening_id IS NOT NULL AND previous_qty IS NOT NULL AND previous_qty > 0 AND from_id IS NULL));
CREATE UNIQUE INDEX original_opening ON operation(product_id,to_id)
    WHERE from_id IS NULL AND opening_id IS NULL;
DROP INDEX one_opening;
CREATE INDEX stock_history ON operation(product_id, to_id);
CREATE INDEX stock_source ON operation(product_id, from_id);
