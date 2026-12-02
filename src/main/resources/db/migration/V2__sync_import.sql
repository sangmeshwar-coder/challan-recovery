CREATE TABLE sync_run (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source            VARCHAR(30)  NOT NULL,
    status            VARCHAR(20)  NOT NULL,
    started_at        TIMESTAMPTZ  NOT NULL,
    finished_at       TIMESTAMPTZ,
    records_received  INT          NOT NULL DEFAULT 0,
    records_inserted  INT          NOT NULL DEFAULT 0,
    records_updated   INT          NOT NULL DEFAULT 0,
    records_unchanged INT          NOT NULL DEFAULT 0,
    records_rejected  INT          NOT NULL DEFAULT 0,
    error_message     VARCHAR(1000),
    CONSTRAINT ck_sync_run_status CHECK (status IN ('RUNNING','SUCCESS','FAILED'))
);
-- used now: "when did this source last succeed?"
CREATE INDEX ix_sync_run_source_started ON sync_run (source, started_at DESC);

CREATE TABLE rejected_record (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sync_run_id   BIGINT       NOT NULL REFERENCES sync_run (id),
    challan_no    VARCHAR(40),
    vehicle_no    VARCHAR(15),
    reason_code   VARCHAR(30)  NOT NULL,
    reason_detail VARCHAR(255),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_rejected_reason CHECK (reason_code IN
        ('MISSING_FIELD','INVALID_AMOUNT','INVALID_VALUE','INVALID_MOBILE'))
);