-- people
CREATE TABLE citizen (
    user_id           VARCHAR(20)  PRIMARY KEY,
    owner_name        VARCHAR(120),
    mobile            VARCHAR(15),
    mobile_valid      BOOLEAN      NOT NULL DEFAULT FALSE,
    language          VARCHAR(30),
    whatsapp_capable  BOOLEAN      NOT NULL DEFAULT FALSE,
    dnd_registered    BOOLEAN      NOT NULL DEFAULT FALSE,
    opted_out         BOOLEAN      NOT NULL DEFAULT FALSE,
    holdout_group     VARCHAR(30),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_citizen_mobile ON citizen (mobile);

-- one person -> many vehicles
CREATE TABLE vehicle (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    vehicle_no     VARCHAR(15)  NOT NULL,
    user_id        VARCHAR(20)  NOT NULL REFERENCES citizen (user_id),
    vehicle_type   VARCHAR(20),
    division_name  VARCHAR(100),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_vehicle_vehicle_no UNIQUE (vehicle_no),
    CONSTRAINT ck_vehicle_type CHECK (vehicle_type IS NULL OR vehicle_type IN
        ('TWO_WHEELER','CAR','AUTO','LMV_COMMERCIAL','HMV','OTHER'))
);
CREATE INDEX ix_vehicle_user ON vehicle (user_id);

-- challan -> vehicle link (nullable: challans may arrive before users)
ALTER TABLE challan ADD COLUMN vehicle_id BIGINT REFERENCES vehicle (id);
CREATE INDEX ix_challan_vehicle_id ON challan (vehicle_id);
CREATE INDEX ix_challan_vehicle_no ON challan (vehicle_no);

-- auto-link, whichever file is imported first
CREATE FUNCTION challan_set_vehicle_id() RETURNS trigger AS $$
BEGIN
    SELECT id INTO NEW.vehicle_id FROM vehicle WHERE vehicle_no = NEW.vehicle_no;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_challan_vehicle
    BEFORE INSERT OR UPDATE OF vehicle_no ON challan
    FOR EACH ROW EXECUTE FUNCTION challan_set_vehicle_id();

CREATE FUNCTION vehicle_backfill_challans() RETURNS trigger AS $$
BEGIN
    UPDATE challan SET vehicle_id = NEW.id
    WHERE vehicle_no = NEW.vehicle_no AND vehicle_id IS NULL;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_vehicle_backfill
    AFTER INSERT ON vehicle
    FOR EACH ROW EXECUTE FUNCTION vehicle_backfill_challans();

-- every message / call, per user and per vehicle
CREATE TABLE contact_attempt (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    client_ref       VARCHAR(60)  NOT NULL,
    user_id          VARCHAR(20)  NOT NULL REFERENCES citizen (user_id),
    vehicle_id       BIGINT       NOT NULL REFERENCES vehicle (id),
    channel          VARCHAR(10)  NOT NULL,
    schedule_step    VARCHAR(20),
    template_name    VARCHAR(80),
    provider_ref     VARCHAR(80),
    status           VARCHAR(20)  NOT NULL DEFAULT 'QUEUED',
    attempt_no       INT          NOT NULL DEFAULT 1,
    challan_count    INT,
    total_due_paise  BIGINT,
    cost_paise       BIGINT,
    sent_at          TIMESTAMPTZ,
    delivered_at     TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_contact_client_ref UNIQUE (client_ref),
    CONSTRAINT ck_contact_channel CHECK (channel IN ('SMS','WHATSAPP','VOICE'))
);
CREATE INDEX ix_contact_vehicle_channel ON contact_attempt (vehicle_id, channel, sent_at);
CREATE INDEX ix_contact_user_sent ON contact_attempt (user_id, sent_at);

CREATE VIEW v_vehicle_contact_counts AS
SELECT user_id, vehicle_id, channel,
       count(*) FILTER (WHERE status <> 'QUEUED')                        AS attempted,
       count(*) FILTER (WHERE status IN ('DELIVERED','READ','ANSWERED')) AS reached,
       max(sent_at)                                                      AS last_contacted_at
FROM contact_attempt GROUP BY user_id, vehicle_id, channel;

-- challan + payment -> citizen in one place
CREATE VIEW v_challan_citizen AS
SELECT c.id AS challan_id, c.challan_no, c.status, c.amount_paise,
       v.id AS vehicle_id, v.vehicle_no, z.user_id, z.mobile, z.language
FROM challan c
LEFT JOIN vehicle v ON v.id = c.vehicle_id
LEFT JOIN citizen z ON z.user_id = v.user_id;

-- new reject reason for the users import (same drop/re-add pattern as V4)
ALTER TABLE rejected_record DROP CONSTRAINT ck_rejected_reason;
ALTER TABLE rejected_record ADD CONSTRAINT ck_rejected_reason CHECK (reason_code IN
    ('MISSING_FIELD','INVALID_AMOUNT','INVALID_VALUE','INVALID_MOBILE','UNKNOWN_CHALLAN','CONFLICTING_OWNER'));