CREATE TABLE campaign (
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name                    VARCHAR(160) NOT NULL,
    status                  VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    start_at                TIMESTAMPTZ,
    min_pending_paise       BIGINT       NOT NULL DEFAULT 30000,
    min_challan_age_days    INT          DEFAULT 15,
    divisions_json          TEXT,
    extra_filters_json      TEXT,
    exclusions_json         TEXT,
    journey_json            TEXT,
    bot_call_rules_json     TEXT,
    estimated_audience      BIGINT       NOT NULL DEFAULT 0,
    estimated_challans      BIGINT       NOT NULL DEFAULT 0,
    estimated_pending_paise BIGINT       NOT NULL DEFAULT 0,
    created_by              VARCHAR(80),
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_campaign_status CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'COMPLETED'))
);

CREATE INDEX ix_campaign_status ON campaign (status, created_at DESC);
