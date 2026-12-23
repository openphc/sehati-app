-- Sehati's own thin patient registry, filled from Raqeem (the source of truth), and the patient's appointment bookings.

-- national_id holds the patient's UPID. Raqeem's details are copied at sign-in (Sehati re-reads the patient every time).
-- withdrawn_at: Raqeem no longer returns the patient (e.g. sharing consent withdrawn); sign-in is refused until it does.
ALTER TABLE sh_patient
    ADD COLUMN phone          VARCHAR(50),
    ADD COLUMN gender         VARCHAR(20),
    ADD COLUMN birth_date     DATE,
    ADD COLUMN synced_at      TIMESTAMPTZ,
    ADD COLUMN withdrawn_at   TIMESTAMPTZ;

-- One booking per notice (the "Book appointment" button of a referral notice), sent straight to Raqeem as a FHIR
-- ServiceRequest. status: SENT (Raqeem accepted it), FAILED (Raqeem refused or could not be reached: can be retried),
-- NOT_SENT (booking to Raqeem is switched off: kept so the flow can be shown, sent on a later retry once it is on).
CREATE TABLE sh_booking (
    id               UUID          PRIMARY KEY,
    patient_id       UUID          NOT NULL REFERENCES sh_patient (id),
    notification_id  UUID          NOT NULL UNIQUE REFERENCES sh_notification (id),
    preferred_date   DATE          NOT NULL,
    status           VARCHAR(20)   NOT NULL,
    attempts         INTEGER       NOT NULL DEFAULT 0,
    http_status      INTEGER,
    error            TEXT,
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,
    sent_at          TIMESTAMPTZ
);
CREATE INDEX sh_booking_patient ON sh_booking (patient_id);
