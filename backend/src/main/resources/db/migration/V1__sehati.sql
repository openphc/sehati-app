-- Sehati patient app (E04): patients, CCE deliveries, notices and Web Push subscriptions.
-- Receive-only (INV-10): nothing here is ever sent to OpenHIM or CCE.

-- The patient, keyed by national ID (the CCE UPID, INV-3). A delivery for an unknown national ID creates a
-- placeholder with source 'cce' and no PIN (INV-8): it cannot sign in until the harness seeds the PIN.
CREATE TABLE sh_patient (
    id            UUID         PRIMARY KEY,
    national_id   VARCHAR(50)  NOT NULL UNIQUE,
    given_name    VARCHAR(100),
    family_name   VARCHAR(100),
    pin           VARCHAR(100),
    source        VARCHAR(20)  NOT NULL DEFAULT 'seed',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Every delivery from the sehati receiver adaptor, stored once (AD-6, INV-6). delivery_id comes from the
-- x-cce-intelligence-delivery-id header, else the intelligence-delivery-id identifier, else a hash of the body.
CREATE TABLE inbound_delivery (
    id             UUID          PRIMARY KEY,
    delivery_id    VARCHAR(200)  NOT NULL UNIQUE,
    resource_type  VARCHAR(50)   NOT NULL,
    national_id    VARCHAR(50),
    payload        TEXT          NOT NULL,
    received_at    TIMESTAMPTZ   NOT NULL
);

-- A notice in the patient's inbox (one per CommunicationRequest delivery that names a patient).
-- received_at, push_sent_at and read_at are the OKR-3 latency telemetry.
CREATE TABLE sh_notification (
    id             UUID          PRIMARY KEY,
    patient_id     UUID          NOT NULL REFERENCES sh_patient (id),
    delivery_id    UUID          NOT NULL UNIQUE REFERENCES inbound_delivery (id),
    title          VARCHAR(200)  NOT NULL,
    body           TEXT          NOT NULL,
    category       VARCHAR(50),
    severity       VARCHAR(20),
    priority       VARCHAR(20),
    action_id      VARCHAR(100),
    step_id        VARCHAR(100),
    sla_status     VARCHAR(30),
    authored_on    TIMESTAMPTZ,
    received_at    TIMESTAMPTZ   NOT NULL,
    push_sent_at   TIMESTAMPTZ,
    read_at        TIMESTAMPTZ
);
CREATE INDEX sh_notification_patient ON sh_notification (patient_id, received_at DESC);

-- A browser's Web Push subscription (one per endpoint; a 404/410 from the push service deletes it).
CREATE TABLE sh_push_subscription (
    id             UUID          PRIMARY KEY,
    patient_id     UUID          NOT NULL REFERENCES sh_patient (id),
    endpoint       VARCHAR(1000) NOT NULL UNIQUE,
    p256dh         VARCHAR(200)  NOT NULL,
    auth           VARCHAR(100)  NOT NULL,
    user_agent     VARCHAR(300),
    created_at     TIMESTAMPTZ   NOT NULL
);
CREATE INDEX sh_push_subscription_patient ON sh_push_subscription (patient_id);
