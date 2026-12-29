-- Sign-in by mobile number (one number can be a whole family's) and booking the referral visit with Raqeem's
-- Appointment endpoint.

-- The referral (Raqeem's ServiceRequest id, e.g. REF-2026-00031) the notice is about: CCE puts the resource that
-- completed the step in CommunicationRequest.about. A booking needs it (Appointment.basedOn).
ALTER TABLE sh_notification
    ADD COLUMN referral_id  VARCHAR(128);

-- One browser can now get the pushes of every patient on a family's account: one row per (endpoint, patient)
-- instead of one per endpoint. V1 declared the endpoint UNIQUE inline, so PostgreSQL named the constraint
-- sh_push_subscription_endpoint_key.
ALTER TABLE sh_push_subscription
    DROP CONSTRAINT IF EXISTS sh_push_subscription_endpoint_key;
ALTER TABLE sh_push_subscription
    ADD CONSTRAINT sh_push_subscription_endpoint_patient_key UNIQUE (endpoint, patient_id);
CREATE INDEX sh_push_subscription_endpoint ON sh_push_subscription (endpoint);

-- The booking is now a FHIR Appointment for a facility (Raqeem books the earliest free slot that day).
-- facility_id: Raqeem's Location id (may contain spaces). event_seq: the n in the X-Source-Event-Id
-- "<booking id>:<n>", raised whenever the patient changes the day or the facility (a plain resend keeps it).
-- outcome_code: Raqeem's refusal code (no_slot, referral_closed, already_booked, ...) or Sehati's own
-- (switched_off, unreachable, refused).
-- appointment_*: what Raqeem booked, read back with GET /Appointment?based-on=ServiceRequest/<referral id>;
-- checked_at: when Sehati last asked (read-backs are throttled).
ALTER TABLE sh_booking
    ADD COLUMN facility_id         VARCHAR(140),
    ADD COLUMN event_seq           INTEGER       NOT NULL DEFAULT 1,
    ADD COLUMN outcome_code        VARCHAR(40),
    ADD COLUMN appointment_id      VARCHAR(140),
    ADD COLUMN appointment_status  VARCHAR(30),
    ADD COLUMN appointment_start   TIMESTAMPTZ,
    ADD COLUMN appointment_end     TIMESTAMPTZ,
    ADD COLUMN practitioner        VARCHAR(200),
    ADD COLUMN location            VARCHAR(200),
    ADD COLUMN checked_at          TIMESTAMPTZ;
