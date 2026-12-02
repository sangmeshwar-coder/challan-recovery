CREATE UNIQUE INDEX uq_sync_run_one_running_per_source
    ON sync_run (source) WHERE status = 'RUNNING';