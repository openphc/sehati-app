# Architecture

## Where Sehati sits

```mermaid
flowchart LR
    subgraph CCE
        INT[Intelligence service]
    end
    subgraph Sehati
        BE[sehati-app<br/>Spring Boot]
        DB[(PostgreSQL<br/>sehati)]
        FE[PWA in the<br/>patient's browser]
    end
    RQ[Raqeem<br/>PHC system, other team]
    PS[Browser push service]

    INT -- "POST /sehati/fhir<br/>CommunicationRequest" --> BE
    BE --- DB
    FE -- "/api/* (session cookie)" --> BE
    BE -- "GET /Patient?identifier=UPID<br/>(sign-in)" --> RQ
    BE -- "POST /ServiceRequest<br/>(booking, switched off)" --> RQ
    BE -- "Web Push (VAPID)" --> PS --> FE
```

- **CCE** decides when a patient should hear about a step of their journey. The journey protocol
  (`saudi-diabetes-journey` 1.0.0) has 10 intelligence actions with destination `PATIENT_APP`. CCE finds Sehati's
  address in its `receiver_adaptor` table (the entry mapped to `PATIENT_APP`), not in the protocol.
- **Sehati** stores each alert as a notice, pushes it to the patient's browser, and shows it in the inbox.
- **Raqeem** is the source of truth for patients. Sehati only keeps a thin copy, refreshed at every sign-in.

## The alerts

Each alert is a FHIR R4 `CommunicationRequest`. The text the patient reads is the action's `title` in the protocol,
so the protocol owns all wording: a new or reworded alert needs no Sehati change.

| Stage · step | Action id | Severity | Category |
|---|---|---|---|
| 1 · PHC referral | `phc-referral-sehati` | medium | notification (has **Book appointment**) |
| 2 · PHC check-in overdue | `phc-checkin-overdue-sehati` | high | reminder |
| 2 · Lab results | `phc-lab-result-sehati` | low | notification |
| 2 · Medicines dispensed | `phc-dispensed-sehati` | low | reminder |
| 2 · Visit closed | `phc-follow-up-sehati` | low | reminder |
| 2 · Upward referral | `upward-referral-sehati` | medium | notification |
| 3 · Hospital check-in overdue | `check-in-overdue-sehati` | high | reminder |
| 3 · Hospital lab results | `lab-result-sehati` | low | notification |
| 3 · Hospital medicines dispensed | `medication-dispensed-sehati` | low | reminder |
| 3 · Downward referral | `downward-referral-sehati` | low | notification |

## Main flows

### 1. CCE delivers an alert

```mermaid
sequenceDiagram
    participant CCE as CCE intelligence
    participant S as sehati-app
    participant DB as PostgreSQL
    participant P as Push service
    CCE->>S: POST /sehati/fhir (Bearer token, X-CCE-Intelligence-Delivery-Id)
    S->>S: check token, parse FHIR R4
    S->>DB: store delivery + notice (one transaction)
    S-->>CCE: 201 Created (or 200 for a repeat delivery id)
    S--)P: after commit, on another thread: Web Push to each subscription
```

- The delivery id makes delivery idempotent: CCE's retries answer `200` and store nothing.
- The push runs after the commit, so `201` always means the notice is stored, and a slow push service never delays CCE.
- A patient Sehati has never seen gets a placeholder account; Raqeem's details are copied at their first sign-in.

### 2. The patient signs in

```mermaid
sequenceDiagram
    participant B as Browser
    participant S as sehati-app
    participant R as Raqeem
    B->>S: POST /api/login (UPID, PIN)
    S->>S: PIN = shared PIN? (constant-time compare)
    S->>R: GET /Patient?identifier=UPID
    alt found
        S->>S: create or refresh the patient
        S-->>B: 204 + session cookie
    else not returned (unknown or consent withdrawn)
        S->>S: mark withdrawn, drop push subscriptions
        S-->>B: 401
    else Raqeem unreachable
        S-->>B: 204 if Sehati already knows the patient, else 503
    end
```

### 3. The patient books an appointment

The patient picks a preferred date on the referral notice. Sehati saves the booking, then (when booking is switched
on) sends it to Raqeem as a `ServiceRequest`, outside the database transaction. The booking is `SENT`, `FAILED`
(can be sent again) or `NOT_SENT` (booking switched off; sent later with **Send again**). See
[raqeem-integration.md](raqeem-integration.md).

## Design decisions

| Decision | Why |
|---|---|
| CCE delivers straight to Sehati; no receiver adaptor | The adaptor only forwarded the resource with CCE's headers. Sehati reads the type from the body and checks CCE's bearer token itself |
| Thin patient registry, Raqeem is the source of truth | Raqeem is built by another team. Re-reading the patient at sign-in keeps details fresh and enforces consent (a patient Raqeem no longer returns cannot sign in) |
| UPID + one shared PIN (`1234`) | Demo only. Anyone who knows a UPID can sign in as that patient |
| Alert wording comes from the protocol | Ten alert types today, more later; no Sehati release for wording changes |
| Booking switched off by default | The Raqeem endpoint is not confirmed. Bookings are kept and can be sent later |
| Online-only PWA, no offline cache | The inbox must show what the server has. The service worker exists only for push |
| Polling every 5 s as well as push | Push is not always available (no permission, iOS outside an installed app, no VAPID keys) |
| One deployable: the jar serves the PWA | Same origin for the API and the app, so a session cookie is enough and there is no CORS |

## Limits (it is a demo)

- The shared PIN is not authentication; do not put real patient data in Sehati.
- Sessions live in memory: a restart signs everyone out.
- One instance only (in-memory sessions, `@Async` push).
