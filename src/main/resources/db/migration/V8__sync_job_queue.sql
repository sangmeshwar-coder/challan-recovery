ALTER TABLE sync_run
    ADD COLUMN IF NOT EXISTS last_cursor VARCHAR(500),
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now();

CREATE TABLE IF NOT EXISTS sync_job (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sync_run_id   BIGINT       NOT NULL REFERENCES sync_run (id) ON DELETE CASCADE,
    source        VARCHAR(30)  NOT NULL,
    job_type      VARCHAR(20)  NOT NULL,
    file_path     VARCHAR(500),
    status        VARCHAR(20)  NOT NULL,
    attempts      INT          NOT NULL DEFAULT 0,
    max_attempts  INT          NOT NULL DEFAULT 3,
    last_error    VARCHAR(1000),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    started_at    TIMESTAMPTZ,
    finished_at   TIMESTAMPTZ,
    CONSTRAINT ck_sync_job_type CHECK (job_type IN ('API_SYNC', 'FILE_IMPORT')),
    CONSTRAINT ck_sync_job_status CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_sync_job_queued
    ON sync_job (status, created_at) WHERE status = 'QUEUED';
