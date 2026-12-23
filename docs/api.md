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
`overdue`.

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
| `POST /api/login` | form: `nationalId` (the UPID), `pin` | `204` + cookie. `400` malformed (field `errors`), `401` "Wrong patient ID or PIN", `503` Raqeem unreachable for a patient Sehati does not know |
| `POST /api/logout` | none | `204` |

Every other `/api` call without a session: `401` "Sign in first".

### Patient and inbox

| Endpoint | Answer |
|---|---|
| `GET /api/me` | `{nationalId, givenName, familyName, displayName, phone, unread}` |
| `GET /api/notifications` | Array of notices, unread first, then newest |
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
  "bookable": true,
  "booking": { "id": "…", "preferredDate": "2026-12-23", "status": "NOT_SENT", "attempts": 0,
               "httpStatus": null, "sentAt": null, "updatedAt": "…" }
}
```

### Booking

| Endpoint | Body | Answer |
|---|---|---|
| `POST /api/notifications/{id}/booking` | `{"preferredDate": "YYYY-MM-DD"}` | The notice with its booking. `400` date outside today … one year ahead; `409` not bookable or already sent |

Booking status: `SENT` (Raqeem accepted; final), `FAILED` (refused or unreachable; can be sent again), `NOT_SENT`
(booking switched off; sent later with another call).

### Push

| Endpoint | Body | Answer |
|---|---|---|
| `GET /api/push/public-key` (open) | none | `{publicKey, enabled}` |
| `POST /api/push/subscription` | the browser's `PushSubscription.toJSON()` | `204`; a known endpoint moves to the signed-in patient |
| `DELETE /api/push/subscription` | `{"endpoint": "…"}` | `204` |

The push message itself: `{"title", "body", "notificationId", "url": "/notices/<id>"}`; `body` is empty when it
would repeat the title.

### Demo

| Endpoint | Answer |
|---|---|
| `GET /api/demo/timeline?nationalId=<UPID>` (open) | Each notice with `receivedAt`, `pushSentAt`, `readAt` and delivery id, for the presenter |
