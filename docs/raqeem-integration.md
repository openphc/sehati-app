# Raqeem integration

Raqeem is the PHC system, built and run by another team (a Frappe "fhir_gateway", FHIR R4 4.0.1). Sehati makes two
calls to it. Both go to `SEHATI_RAQEEM_BASE_URL` with `Authorization: token <api key>:<api secret>`.

| Call | When | Status |
|---|---|---|
| `GET {base}/Patient?identifier=<UPID>` | Every sign-in | Live against the Raqeem team's dev API |
| `POST {base}/ServiceRequest` | The patient books an appointment | Built, **switched off** until the Raqeem team confirms it |

## 1. Patient lookup (sign-in)

```http
GET {base}/Patient?identifier=<UPID>
Authorization: token <key>:<secret>
Accept: application/fhir+json
```

Sehati reads from the first matching patient:

| Sehati field | From Raqeem |
|---|---|
| UPID | The identifier whose type code is `UPID` (or whose system ends in `/upid`); else the UPID asked for |
| Given / family name | `name[0].given` / `family`, falling back to `name[0].text` |
| Gender | `gender` |
| Birth date | `birthDate` when it is a full date (`YYYY-MM-DD`); a year or year-month is left out |
| Phone | First `telecom` with system `phone` |

Results:

| Raqeem answers | Sehati does |
|---|---|
| A bundle with the patient | Creates or refreshes the patient; sign-in succeeds |
| Empty bundle, `404` or `410` | Treats it as unknown or consent withdrawn: refuses sign-in, marks the patient withdrawn, drops push subscriptions |
| Anything else (timeout, `5xx`, `401`) | Raqeem unavailable: a known patient signs in with Sehati's copy, anyone else gets `503` |

Observed on the Raqeem team's dev API (Dec 2026): only some patients have a UPID, and a patient whose sharing is
set to "No" is not returned at all, so they cannot sign in to Sehati.

## 2. Booking

Sent when the patient books on a bookable notice and `SEHATI_BOOKING_ENABLED=true`. The shape follows the
`ServiceRequest` in the Raqeem team's Postman collection.

```http
POST {base}/ServiceRequest
Authorization: token <key>:<secret>
Content-Type: application/fhir+json
X-Source-Event-Id: <booking id>:<preferred date>
X-Correlation-Id: <CCE delivery id of the referral notice>
```

```json
{
  "resourceType": "ServiceRequest",
  "id": "<booking id>",
  "status": "active",
  "intent": "order",
  "category": [{ "coding": [{ "system": "http://snomed.info/sct", "code": "3457005", "display": "Patient referral" }] }],
  "subject": {
    "reference": "Patient/<UPID>", "type": "Patient",
    "identifier": { "type": { "coding": [{ "code": "UPID", "display": "UPID" }] }, "value": "<UPID>" }
  },
  "occurrencePeriod": { "start": "2026-12-23" },
  "authoredOn": "<now>",
  "requester": { "display": "Patient via Sehati" },
  "performer": [{ "identifier": { "value": "<SEHATI_BOOKING_PERFORMER>" } }],
  "reasonCode": [{ "text": "Appointment booked by the patient in Sehati" }],
  "note": [{ "text": "Preferred date 2026-12-23, chosen in Sehati for the notice '<title>'" }]
}
```

- `performer` is left out while `SEHATI_BOOKING_PERFORMER` is empty.
- `X-Source-Event-Id` changes with the date: sending the same booking again is the same event for Raqeem; a new date
  is a new one.
- Any `2xx` is `SENT`. Any other answer, or no answer, is `FAILED`, with the status and the first 500 characters of
  the error kept on the booking; the patient can send it again.

## What is configuration and what is code

Every value Raqeem might change is a setting (see the configuration table in [backend.md](backend.md)); the defaults
are what is shown above.

| Setting (env var) | Default |
|---|---|
| Base URL, credentials, credentials header (`SEHATI_RAQEEM_BASE_URL`, `_API_KEY`, `_API_SECRET`, `_AUTH_HEADER`) | none, none, none, `Authorization` |
| Patient lookup path (`SEHATI_RAQEEM_PATIENT_PATH`) | `/Patient?identifier={upid}` |
| UPID identifier type code (`SEHATI_RAQEEM_UPID_TYPE`) | `UPID` |
| Booking on/off, path (`SEHATI_BOOKING_ENABLED`, `SEHATI_BOOKING_PATH`) | off, `/ServiceRequest` |
| Booking header names (`SEHATI_BOOKING_SOURCE_EVENT_HEADER`, `_CORRELATION_HEADER`; empty: not sent) | `X-Source-Event-Id`, `X-Correlation-Id` |
| Booking category, reason, performer, requester (`SEHATI_BOOKING_CATEGORY`, `_REASON`, `_PERFORMER`, `_REQUESTER`) | SNOMED 3457005, the text above, none, `Patient via Sehati` |

Still code: that Raqeem speaks FHIR R4 JSON (a Bundle or a Patient back from the lookup; a ServiceRequest posted for a
booking), the fields of that ServiceRequest (for example the date in `occurrencePeriod.start`), and the
`token <key>:<secret>` / `Bearer <token>` credential formats.

## To confirm with the Raqeem team

| Question | If the answer differs from the default |
|---|---|
| Is `POST /fhir/ServiceRequest` the endpoint for patient bookings from Sehati? | Another path: `SEHATI_BOOKING_PATH`. A non-FHIR body: code change |
| Is `occurrencePeriod.start` where the preferred date should go? | Code change in `BookingService` |
| Raqeem's code for each PHC (`performer.identifier.value`) | `SEHATI_BOOKING_PERFORMER` |
| Header names for the event and correlation ids, and the category they expect | `SEHATI_BOOKING_*_HEADER`, `SEHATI_BOOKING_CATEGORY` |
| Is the API key we have allowed to create `ServiceRequest`s? | Booking fails with `401`/`403` until it is |
| Will every patient get a UPID? Do outreach patients appear in the FHIR API? | Patients without one cannot sign in |

Once confirmed, enabling booking is config only: set `SEHATI_BOOKING_ENABLED=true` (plus any of the settings above)
and restart. Bookings saved meanwhile as `NOT_SENT` can then be sent from the notice with **Send again**.
