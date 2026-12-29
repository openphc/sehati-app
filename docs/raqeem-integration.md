# Raqeem integration

Raqeem is the PHC system, built and run by another team (a Frappe "fhir_gateway", FHIR R4 4.0.1). Every call goes to
`SEHATI_RAQEEM_BASE_URL` (the site's FHIR base, e.g. `https://<site>/fhir`) with
`Authorization: token <api key>:<api secret>`. The shapes below follow the Raqeem team's Postman collection
("FHIR R4 API of the facility site").

| Call | When | Status |
|---|---|---|
| `GET {base}/Patient?identifier=<UPID>` | Sign-in with a patient ID | Live against the Raqeem team's dev API |
| `GET {base}/Patient?phone=<digits>` | Sign-in with a mobile number | Live against the dev API (`?phone=0501234567` and `?phone=966501234567` return the same patient) |
| `GET {base}/Location?_count=50` | The booking form's facility list | Built |
| `POST {base}/Appointment` | The patient books the referral visit | Built, **switched off** by default (`SEHATI_BOOKING_ENABLED`) |
| `GET {base}/Appointment?based-on=ServiceRequest/<referral id>` | After a booking is sent: what was booked | Built |

## 1. Patient lookup (sign-in)

The patient types a **mobile number or a patient ID** and the shared PIN. Sehati strips spaces, dashes, dots and
parentheses; what is left is a mobile number if it is `+` (optional) and 9 to 15 digits, else a patient ID (UPID).

### By patient ID

```http
GET {base}/Patient?identifier=<UPID>
Authorization: token <key>:<secret>
Accept: application/fhir+json
```

### By mobile number

```http
GET {base}/Patient?phone=966550100101
Authorization: token <key>:<secret>
Accept: application/fhir+json
```

- The number is sent as digits only (a `+` is dropped). Raqeem compares the **last 9 digits**, so `0550100101` and
  `+966550100101` are the same number; fewer than 9 digits match nobody.
- The answer is a Bundle of **every patient on the number**: a family may share one. Only patients who agreed to
  share are returned.

### What Sehati reads

From each patient returned:

| Sehati field | From Raqeem |
|---|---|
| UPID | The identifier whose type code is `UPID` (or whose system ends in `/upid`); else the UPID asked for (by ID) or `Patient.id` (by phone; it is the UPID on Raqeem) |
| Given / family name | `name[0].given` / `family`, falling back to `name[0].text` |
| Gender | `gender` |
| Birth date | `birthDate` when it is a full date (`YYYY-MM-DD`); a year or year-month is left out |
| Phone | First `telecom` with system `phone` |

### Results

| Raqeem answers | By patient ID | By mobile number |
|---|---|---|
| Patients | Creates or refreshes the patient; signed in | Creates or refreshes every patient; signed in to an account holding them all |
| Empty bundle, `404` (or `410` by ID) | Unknown or consent withdrawn: refuses sign-in, marks the patient withdrawn, drops push subscriptions | `401` "No patient with this mobile number". **Nobody is withdrawn**: a patient missing from a phone search may just have another number |
| Anything else (timeout, `5xx`, `401`) | Raqeem unavailable: a known patient signs in with Sehati's copy, anyone else gets `503` | Raqeem unavailable: Sehati's own patients (not withdrawn) whose stored phone has the same last 9 digits; none: `503` |

With several patients on the account, the app asks "Who are you viewing?" after sign-in and shows a patient switcher
in the top bar. A browser that enabled notifications gets the pushes of every patient on the account; the push then
says whom it is for ("For Noura Sample").

Observed on the Raqeem team's dev API (Dec 2026): only some patients have a UPID, and a patient whose sharing is
set to "No" is not returned at all, so they cannot sign in to Sehati.

## 2. Booking the referral visit

### Where the referral id comes from

A booking is based on the referral Raqeem opened (its `ServiceRequest` id, the Outreach Referral name such as
`REF-2026-00012`). CCE puts the resource that completed the step into the CommunicationRequest's `about`, next to the
protocol:

```json
"about": [
  { "type": "PlanDefinition", "identifier": { "system": "http://openphc.org/fhir/protocol-canonical", "value": "…|1.0.0" } },
  { "reference": "ServiceRequest/REF-2026-00031" }
]
```

Sehati keeps the id of the first `about` entry that references a `ServiceRequest` (identifier-only entries are
skipped) on the notice. A notice gets **Book appointment** only when its action id is in `SEHATI_BOOKING_ACTION_IDS`
**and** it has a referral id; a referral notice without one says "This referral can't be booked from Sehati yet".

### The facility list

```http
GET {base}/Location?_count=50
```

`Location.id` is the facility id the Appointment names (`Location/<id>`; ids can contain spaces, e.g. `Sample PHC`),
`name` is shown. Only a facility on this list can be booked: Sehati refuses any other (`400`). It keeps the list for
5 minutes; when Raqeem cannot answer it uses the last list, else answers `503`. The only facility, when there is one,
is preselected.

### The request

Sent when the patient books and `SEHATI_BOOKING_ENABLED=true`. The day must be **tomorrow to 14 days ahead** in the
booking zone; Sehati checks that before sending. Raqeem books the **earliest free slot** on that day.

```http
POST {base}/Appointment
Authorization: token <key>:<secret>
Content-Type: application/fhir+json
X-Source-Event-Id: <booking id>:<n>
X-Correlation-Id: <CCE delivery id of the referral notice>
```

```json
{
  "resourceType": "Appointment",
  "id": "<booking id>",
  "status": "proposed",
  "basedOn": [{ "reference": "ServiceRequest/REF-2026-00031" }],
  "requestedPeriod": [{ "start": "2026-12-29T10:30:00Z" }],
  "participant": [
    { "actor": { "reference": "Patient/<UPID>" }, "status": "needs-action" },
    { "actor": { "reference": "Location/Sample PHC" }, "status": "needs-action" }
  ]
}
```

- `requestedPeriod.start` is `<day>T<SEHATI_BOOKING_TIME>:00Z` (default `10:30`), written as in Raqeem's examples;
  Raqeem books the earliest free slot that day. `SEHATI_BOOKING_ZONE` (default `Asia/Kolkata`, IST, for now) decides
  which days are "tomorrow to 14 days ahead" and how the booked time is shown.
- `X-Source-Event-Id` (Raqeem: required, 1-128 of `A-Z a-z 0-9 . _ :` and `-`, unique per event; re-posting an id
  returns the earlier outcome and is never applied twice) is `<booking id>:<n>`. `n` starts at 1 and goes up when
  the patient picks another day or facility (facility ids are not embedded: they can contain spaces), and when the
  patient tries again after Raqeem refused with a reason (re-posting that id would only read the refusal back). A
  resend after no answer, a `503` or an unexplained refusal keeps the id.

### The answer

| Raqeem answers | Booking | The patient reads |
|---|---|---|
| `201` processed, `202` received (processed shortly), `200` a re-post of a processed event | `SENT` | "Booking received, confirming…" until the appointment is read back |
| A refusal naming `already_booked` | `SENT` | The booked appointment |
| `4xx` naming `no_slot` | `FAILED` | "There is no free slot at this facility on that day. Please pick another day." |
| … `referral_closed` | `FAILED` | "This referral is closed at your PHC, so it can't be booked any more." |
| … `wrong_patient` | `FAILED` | "This referral is for another patient, so it can't be booked from here." |
| … `facility_not_found` | `FAILED` | "Your PHC does not know this facility. Please pick another one." |
| … `date_out_of_window` | `FAILED` | "Please pick a day from tomorrow to 14 days ahead." |
| … `sharing_not_consented` | `FAILED` | "Your PHC record is not shared with Sehati, so the visit can't be booked here. Please call your PHC." |
| … `no_referral` | `FAILED` | "Your PHC has no record of this referral yet. Please try again later." |
| … `bad_request` | `FAILED` | "Your PHC could not read the booking. Please try again later." |
| `503` (inbound switched off at the site) | `FAILED` | "Booking is switched off at the PHC right now. Please try again later." |
| No answer (timeout, connection refused) | `FAILED` | "Your PHC could not be reached. Please try again." |
| Any other refusal | `FAILED` | "Your PHC could not take the booking. Please try again later." |

The refusal code is looked for in the OperationOutcome's `diagnostics` (all issues). The booking keeps the HTTP
status, the outcome code and the diagnostics (first 500 characters). A `FAILED` booking can be sent again.

### Reading back the appointment

```http
GET {base}/Appointment?based-on=ServiceRequest/REF-2026-00031
```

Right after a `201`/`202` (after a `202` it may not exist yet), and again when the inbox or the notice is read while
the booking is `SENT` without an appointment (at most every 30 s per booking). From the Bundle (a live appointment
first, then the latest), Sehati keeps `id`, `status` (booked, checked-in, fulfilled, cancelled, noshow), `start`,
`end`, the `Location` participant's display and the `Practitioner` participant's display. The notice then shows
"Booked: Tue 29 Dec, 09:00 · Dr Sample Doctor · Sample PHC", the time in the booking zone.

## What is configuration and what is code

Every value Raqeem might change is a setting (see the configuration table in [backend.md](backend.md)); the defaults
are what is shown above.

| Setting (env var) | Default |
|---|---|
| Base URL, credentials, credentials header (`SEHATI_RAQEEM_BASE_URL`, `_API_KEY`, `_API_SECRET`, `_AUTH_HEADER`) | none, none, none, `Authorization` |
| Patient lookup by ID, by phone (`SEHATI_RAQEEM_PATIENT_PATH`, `SEHATI_RAQEEM_PATIENT_PHONE_PATH`) | `/Patient?identifier={upid}`, `/Patient?phone={phone}` |
| UPID identifier type code (`SEHATI_RAQEEM_UPID_TYPE`) | `UPID` |
| Booking on/off, bookable actions, path (`SEHATI_BOOKING_ENABLED`, `_ACTION_IDS`, `_PATH`) | off, `phc-referral-sehati`, `/Appointment` |
| Booking header names (`SEHATI_BOOKING_SOURCE_EVENT_HEADER`, `_CORRELATION_HEADER`; empty: not sent) | `X-Source-Event-Id`, `X-Correlation-Id` |
| Booking zone and time of day (`SEHATI_BOOKING_ZONE`, `SEHATI_BOOKING_TIME`) | `Asia/Kolkata`, `10:30` |
| Facility list, appointment read-back (`SEHATI_BOOKING_FACILITIES_PATH`, `SEHATI_BOOKING_APPOINTMENTS_PATH`) | `/Location?_count=50`, `/Appointment?based-on=ServiceRequest/{referral}` |

Still code: that Raqeem speaks FHIR R4 JSON (Bundles of Patient, Location and Appointment; an OperationOutcome back
from a booking), the fields of the Appointment Sehati posts, the refusal codes, the 14-day window and the
`token <key>:<secret>` / `Bearer <token>` credential formats.

## To confirm with the Raqeem team

| Question | If the answer differs from the default |
|---|---|
| Can the Appointment leave out the `Location` participant and default to the referral's PHC (the facility the referral was opened for)? The patient would then not have to pick | Code change in `BookingService` (and the form) |
| The site's time zone: the dev site runs on IST; will Saudi sites use Asia/Riyadh? | `SEHATI_BOOKING_ZONE=Asia/Riyadh` |
| The exact shape of a refusal: status code(s) and how the code appears in `diagnostics` (e.g. `no_slot: …`) | Sehati looks for the code anywhere in the diagnostics; a different place (e.g. `issue.details.coding`) is a code change in `RaqeemClient` |
| Is the API key we have an enabled inbound source (FHIR Inbound role) that may also read (Location, Appointment, Patient)? | Booking fails with `403` until it is |
| Will CCE always put the referral (`ServiceRequest/<id>`) in `CommunicationRequest.about` for the referral alert, and is that id the Outreach Referral name the Appointment's `basedOn` expects? | Without it the notice cannot be booked from Sehati |
| Will every patient get a UPID? Do outreach patients appear in the FHIR API? | Patients without one cannot sign in |

Once confirmed, enabling booking is config only: set `SEHATI_BOOKING_ENABLED=true` (plus any of the settings above)
and restart. Bookings saved meanwhile as `NOT_SENT` can then be sent from the notice with **Send again** (after
picking a facility).
