ALTER TABLE campaign
    ADD COLUMN IF NOT EXISTS filter_json JSONB,
    ADD COLUMN IF NOT EXISTS data_as_of TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS launched_at TIMESTAMPTZ;

ALTER TABLE campaign DROP CONSTRAINT IF EXISTS ck_campaign_status;
ALTER TABLE campaign ADD CONSTRAINT ck_campaign_status CHECK (
    status IN ('DRAFT', 'SCHEDULED', 'RUNNING', 'PAUSED', 'COMPLETED')
);

CREATE TABLE campaign_audience (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    campaign_id      BIGINT       NOT NULL REFERENCES campaign (id),
    user_id          VARCHAR(20)  NOT NULL REFERENCES citizen (user_id),
    mobile           VARCHAR(15),
    language         VARCHAR(30),
    pending_paise    BIGINT       NOT NULL DEFAULT 0,
    challan_count    INT          NOT NULL DEFAULT 0,
    is_holdout       BOOLEAN      NOT NULL DEFAULT FALSE,
    exclusion_reason VARCHAR(30),
    state            VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    current_step     INT          NOT NULL DEFAULT 0,
    next_action_at   TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_campaign_audience_user UNIQUE (campaign_id, user_id),
    CONSTRAINT ck_campaign_audience_state CHECK (
        state IN ('PENDING', 'SENT', 'PAID', 'STOPPED', 'FAILED', 'EXCLUDED')
    )
);

CREATE INDEX ix_campaign_audience_due ON campaign_audience (state, next_action_at);

CREATE TABLE campaign_audience_challan (
    audience_id  BIGINT NOT NULL REFERENCES campaign_audience (id),
    challan_id   BIGINT NOT NULL REFERENCES challan (id),
    amount_paise BIGINT NOT NULL,
    PRIMARY KEY (audience_id, challan_id)
);

CREATE TABLE message_log (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_ref      VARCHAR(80)  NOT NULL,
    audience_id     BIGINT       NOT NULL REFERENCES campaign_audience (id),
    channel         VARCHAR(10)  NOT NULL,
    step            INT          NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'QUEUED',
    provider_msg_id VARCHAR(120),
    failure_reason  TEXT,
    segments        INT,
    cost_paise      BIGINT,
    sent_at         TIMESTAMPTZ,
    delivered_at    TIMESTAMPTZ,
    read_at         TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_message_log_client_ref UNIQUE (client_ref),
    CONSTRAINT ck_message_log_channel CHECK (channel IN ('SMS', 'WHATSAPP', 'VOICE')),
    CONSTRAINT ck_message_log_status CHECK (status IN ('QUEUED', 'SUBMITTED', 'DELIVERED', 'READ', 'FAILED'))
);

CREATE INDEX ix_message_log_provider_msg_id ON message_log (provider_msg_id);
CREATE INDEX ix_message_log_audience ON message_log (audience_id, status, delivered_at DESC);
