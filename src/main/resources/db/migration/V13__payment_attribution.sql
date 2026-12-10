CREATE TABLE payment_attribution (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    challan_id     BIGINT      NOT NULL REFERENCES challan (id),
    audience_id    BIGINT      NOT NULL REFERENCES campaign_audience (id),
    message_log_id BIGINT      NOT NULL REFERENCES message_log (id),
    channel        VARCHAR(10) NOT NULL,
    amount_paise   BIGINT      NOT NULL,
    attributed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_payment_attribution_challan UNIQUE (challan_id)
);
