ALTER TABLE campaign_audience
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS leased_until TIMESTAMPTZ;

ALTER TABLE campaign DROP CONSTRAINT IF EXISTS ck_campaign_status;
ALTER TABLE campaign ADD CONSTRAINT ck_campaign_status CHECK (
    status IN ('DRAFT', 'PREPARING', 'SCHEDULED', 'RUNNING', 'PAUSED', 'COMPLETED')
);

CREATE INDEX IF NOT EXISTS ix_campaign_audience_user_id ON campaign_audience (user_id);
CREATE INDEX IF NOT EXISTS ix_campaign_audience_challan_challan_id ON campaign_audience_challan (challan_id);
CREATE INDEX IF NOT EXISTS ix_challan_vehicle_pending ON challan (vehicle_id) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS ix_payment_paid_at_success ON payment (paid_at) WHERE status = 'SUCCESS';
