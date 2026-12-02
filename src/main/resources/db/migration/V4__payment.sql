CREATE TABLE payment (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    challan_id        BIGINT       NOT NULL REFERENCES challan (id),
    receipt_ref       VARCHAR(60)  NOT NULL,
    status            VARCHAR(20)  NOT NULL,
    amount_paise      BIGINT       NOT NULL,
    paid_at           TIMESTAMPTZ  NOT NULL,
    payment_channel   VARCHAR(20)  NOT NULL,
    pos_terminal_id   VARCHAR(30),
    location_code     VARCHAR(30),
    portal_updated_at TIMESTAMPTZ  NOT NULL,
    received_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_payment_challan_receipt UNIQUE (challan_id, receipt_ref),
    CONSTRAINT ck_payment_amount_positive CHECK (amount_paise > 0),
    CONSTRAINT ck_payment_status CHECK (status IN ('SUCCESS','REVERSED','REFUNDED')),
    CONSTRAINT ck_payment_channel CHECK (payment_channel IN ('POS','WEBSITE','APP','COURT','OTHER'))
);

ALTER TABLE rejected_record DROP CONSTRAINT ck_rejected_reason;
ALTER TABLE rejected_record ADD CONSTRAINT ck_rejected_reason CHECK (reason_code IN
    ('MISSING_FIELD','INVALID_AMOUNT','INVALID_VALUE','INVALID_MOBILE','UNKNOWN_CHALLAN'));