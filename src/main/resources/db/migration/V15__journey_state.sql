ALTER TABLE campaign_audience
    ADD COLUMN current_node_id  VARCHAR(40),
    ADD COLUMN node_entered_at  TIMESTAMPTZ,
    ADD COLUMN cycle_started_at TIMESTAMPTZ,
    ADD COLUMN cycle_no         INT NOT NULL DEFAULT 1;

ALTER TABLE message_log
    ADD COLUMN node_id  VARCHAR(40),
    ADD COLUMN cycle_no INT NOT NULL DEFAULT 1;
