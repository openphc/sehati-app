# API reference

Two groups of endpoints:

- **`fhir-in`**, for CCE: FHIR R4, answers are `OperationOutcome`. No patient session; guarded by a bearer token when
  `SEHATI_INBOUND_TOKEN` is set.
- **`/api`**, for the PWA: JSON, a session cookie (`SEHATI_SESSION`) after sign-in, errors as
  `application/problem+json`.

## fhir-in (for CCE)

### `POST /sehati/fhir`

The address CCE's `PATIENT_APP` receiver-adaptor entry points at. Takes one FHIR R4 resource; the type comes from the
body. `POST /fhir` is the same. `POST /sehati/fhir/{type}` and `/fhir/{type}` are the older route through the
receiver adaptor and OpenHIM; the body's `resourceType` still wins.

Headers:

| Header | Required | What |
|---|---|---|
| `Content-Type: application/fhir+json` | yes | |
| `Authorization: Bearer <token>` | when `SEHATI_INBOUND_TOKEN` is set | CCE's `config.authValue` |
| `X-CCE-Intelligence-Delivery-Id` | recommended | Makes retries idempotent. Without it, the delivery-id identifier in the body is used, then a hash of the body |

Example body (what CCE sends for the Stage 1 referral; shortened):

```json
{
  "resourceType": "CommunicationRequest",
  "status": "active",
  "priority": "urgent",
  "identifier": [{ "system": "http://openphc.org/fhir/intelligence-delivery-id", "value": "<delivery id>" }],
  "category": [{ "coding": [{ "system": "http://terminology.hl7.org/CodeSystem/communication-category", "code": "notification" }] }],
  "subject":   { "type": "Patient", "identifier": { "system": "http://openphc.org/fhir/patient-upid", "value": "<UPID>" } },
  "recipient": [{ "type": "Patient", "identifier": { "system": "http://openphc.org/fhir/patient-upid", "value": "<UPID>" } }],
  "about": [
    { "type": "PlanDefinition", "identifier": { "system": "http://openphc.org/fhir/protocol-canonical", "value": "http://openphc.org/PlanDefinition/saudi-diabetes-journey|1.0.0" } },
    { "reference": "ServiceRequest/REF-2026-00031" }
  ],
  "payload": [{ "contentString": "Referral to the PHC has been issued. Please book an appointment." }],
  "reasonCode": [{ "coding": [{ "system": "http://openphc.org/fhir/CodeSystem/cce-trigger-reason", "code": "completion" }] }],
  "authoredOn": "2026-12-22T04:43:59.746Z",
  "extension": [
    { "url": "http://openphc.org/fhir/StructureDefinition/cce-severity", "valueCode": "medium" },
    { "url": "http://openphc.org/fhir/StructureDefinition/cce-step-status", "valueCode": "completed" },
    { "url": "http://openphc.org/fhir/StructureDefinition/cce-protocol-step-id", "valueString": "phc-referral" },
    { "url": "http://openphc.org/fhir/StructureDefinition/cce-intelligence-action-id", "valueString": "phc-referral-sehati" },
    { "url": "http://openphc.org/fhir/StructureDefinition/cce-destination", "valueString": "PATIENT_APP" }
  ]
}
```

An overdue reminder also has `cce-sla-status` = `overdue`, `cce-step-status` = `not-started` and trigger reason
`overdue`. The `ServiceRequest` in `about` is the referral the step completed (Raqeem's referral id): Sehati keeps it on
the notice, and a booking is based on it. Identifier-only `about` entries (the PlanDefinition) are ignored.

Answers:

| Case | Status | Notes |
|---|---|---|
| New delivery | `201` | `Location: /fhir/{type}/{id}`; OperationOutcome "Stored as notice <id>" |
| Delivery id seen before | `200` | Same `Location`; nothing stored, no push |
| Not FHIR R4 JSON | `400` | Nothing stored |
| Token set, missing or wrong | `401` | `WWW-Authenticate: Bearer`; nothing stored |
| Valid FHIR, not a `CommunicationRequest` | `201` | Stored and logged, no notice |
| `CommunicationRequest` without a `patient-upid` identifier | `201` | Stored, no notice, warning logged |
| UPID Sehati has not seen | `201` | Placeholder patient created; the notice is kept |

Test it locally:

```bash
curl -i -X POST http://localhost:8122/sehati/fhir \
  -H 'Content-Type: application/fhir+json' \
  -H "X-CCE-Intelligence-Delivery-Id: $(uuidgen)" \
  -d @communication-request.json
```

## /api (for the PWA)

### Session

| Endpoint | Body | Answer |
|---|---|---|
| `POST /api/login` | form: `login` (a mobile number or a patient ID/UPID), `pin` | `204` + cookie. `400` malformed (field `errors`), `401` "Wrong mobile number, patient ID or PIN" or "No patient with this mobile number", `503` Raqeem unreachable and Sehati cannot sign the patient in on its own copy |
| `POST /api/logout` | none | `204` |

`login` is a mobile number when, without spaces, dashes, dots and parentheses, it is `+` (optional) and 9 to 15
digits; anything else is a patient ID (letters, digits and `-`, at most 50). A mobile number signs in to an account
holding **every patient on that number** (a family may share one); a patient ID to an account of one.

Every other `/api` call without a session: `401` "Sign in first".

### Account and the patient being viewed

Every inbox, booking and push call is about the **selected** patient of the account. After sign-in it is the first
patient; with several, the app asks whom to view first (`chosen` is `false` until then).

| Endpoint | Answer |
|---|---|
| `GET /api/me` | `{nationalId, givenName, familyName, displayName, phone, unread, profiles, chosen}`: the selected patient, every patient on the account (`profiles`: `[{nationalId, displayName, unread}]`), and whether one was picked |
| `GET /api/profiles` | `[{nationalId, displayName, unread}]` |
| `POST /api/profiles/{nationalId}/select` | View this patient: answers as `/api/me` (`chosen` true). `403` when the patient is not on the account |

### Patient and inbox

| Endpoint | Answer |
|---|---|
| `GET /api/notifications` | Array of the selected patient's notices, unread first, then newest |
| `GET /api/notifications/{id}` | One notice; `404` if it is not the patient's |
| `POST /api/notifications/{id}/read` | The notice, marked read (first time only) |
| `POST /api/notifications/read-all` | `{"marked": <count>}`; every unread notice of the patient |

A notice:

```json
{
  "id": "…", "title": "…", "body": "…",
  "category": "notification", "severity": "medium", "priority": "urgent",
  "actionId": "phc-referral-sehati", "stepId": "phc-referral", "slaStatus": null,
  "authoredOn": "…", "receivedAt": "…", "readAt": null,
  "referralId": "REF-2026-00031",
  "bookable": true, "notBookableReason": null, "bookingFrom": "2026-12-29", "bookingTo": "2027-01-11",
  "booking": {
    "id": "…", "preferredDate": "2026-12-29", "facilityId": "Sample PHC", "status": "SENT", "attempts": 1,
    "httpStatus": 201, "outcome": null, "message": null, "sentAt": "…", "updatedAt": "…", "zone": "Asia/Kolkata",
    "appointment": { "id": "HLC-APP-2026-00001", "status": "booked", "start": "2026-12-29T03:30:00Z",
                     "end": "2026-12-29T03:45:00Z", "practitioner": "Dr Sample Doctor", "location": "Sample PHC" }
  }
}
```

- `bookable`: the action id is in `SEHATI_BOOKING_ACTION_IDS` and the notice has a `referralId`. A referral notice
  without one has `bookable: false` and `notBookableReason` "This referral can't be booked from Sehati yet".
- `bookingFrom`/`bookingTo`: tomorrow and 14 days ahead in the booking zone (only when bookable).
- `booking.outcome`/`message`: Raqeem's refusal code (`no_slot`, `referral_closed`, `already_booked`, …) or Sehati's own
  (`switched_off`, `unreachable`, `refused`), and what to tell the patient. See
  [raqeem-integration.md](raqeem-integration.md).
- `booking.appointment`: what Raqeem booked, once read back (`null` until then); show `start` in `booking.zone`.

### Booking

| Endpoint | Body | Answer |
|---|---|---|
| `GET /api/facilities` | none | `[{id, name, preselected}]`: Raqeem's facilities (kept 5 min); `preselected`: the only one. Only these facilities can be booked. `503` Raqeem unreachable and nothing to fall back on |
| `POST /api/notifications/{id}/booking` | `{"preferredDate": "YYYY-MM-DD", "facilityId": "<Location id>"}` | The notice with its booking. `400` day outside tomorrow … 14 days ahead, or no facility (none sent and no default) while booking is on; `409` not bookable (`detail` says why) or already sent |

Booking status: `SENT` (Raqeem has it: `201`/`202`, or `already_booked`; final), `FAILED` (refused or unreachable;
can be sent again, with another day or facility too), `NOT_SENT` (booking switched off; sent later with another
call). Raqeem books the earliest free slot on the day asked for.

### Push

| Endpoint | Body | Answer |
|---|---|---|
| `GET /api/push/public-key` (open) | none | `{publicKey, enabled}` |
| `POST /api/push/subscription` | the browser's `PushSubscription.toJSON()` | `204`; the browser now gets the pushes of every patient on the account (rows for anyone else on that endpoint are dropped) |
| `DELETE /api/push/subscription` | `{"endpoint": "…"}` | `204`; for every patient on the account |

The push message itself: `{"title", "body", "notificationId", "url": "/notices/<id>"}`; `body` is empty when it
would repeat the title. When the browser gets several patients' pushes, `body` starts with "For <patient name>".

### Demo

| Endpoint | Answer |
|---|---|
| `GET /api/demo/timeline?nationalId=<UPID>` (open) | Each notice with `receivedAt`, `pushSentAt`, `readAt` and delivery id, for the presenter |
