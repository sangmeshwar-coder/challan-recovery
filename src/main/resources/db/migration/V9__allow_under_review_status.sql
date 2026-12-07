ALTER TABLE challan
    ALTER COLUMN vehicle_type DROP NOT NULL,
    DROP CONSTRAINT IF EXISTS ck_challan_status,
    ADD CONSTRAINT ck_challan_status
        CHECK (status IN ('PENDING', 'PAID', 'COURT', 'DISPUTED', 'CANCELLED', 'DISPOSED', 'UNDER_REVIEW', 'DISPUTED'));