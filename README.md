# Sehati app (demo)

Stand-in for the Sehati patient app in the Saudi journey demo (E04). It is a mobile-first, installable PWA where a
patient signs in with a national ID and a PIN. CCE notices (referrals, results, medicines, reminders) show up in the
patient's inbox, with a Web Push for each new notice.

Sehati is **receive-only** (INV-10). It has no outbox and no OpenHIM client, and it sends no read receipts upstream.
Read status stays in its own database (`read_at`).

```text
CCE Intelligence -> sehati-cce-receiver-adaptor (:8112) -> OpenHIM /sehati/fhir/* -> sehati-app:8080 /sehati/fhir/{type}
                                                                                   -> Web Push -> the patient's browser
```

## Receiving deliveries (`fhir-in`)

`POST /fhir/{type}` and `POST /sehati/fhir/{type}` take one FHIR R4 resource (JSON). The OpenHIM route keeps the
incoming path, so the second form is the one used. No sign-in is needed, because OpenHIM forwards without credentials.

| Case | Answer |
|---|---|
| New delivery | `201`, sent after the commit. `Location: /fhir/{type}/{id}`, with an OperationOutcome body |
| Known delivery id (adaptor retry) | `200`, with the same `Location`. Nothing is stored and no push is sent |
| Not FHIR R4 JSON (`{oops`, no `resourceType`, empty body) | `400` OperationOutcome. Nothing is stored |
| Valid FHIR that is not a `CommunicationRequest` | `201`. The delivery is stored and logged, with no notice |
| `CommunicationRequest` without a `patient-upid` identifier | `201`. The delivery is stored with no notice and a warning is logged |
| Unknown national ID | `201`. A placeholder patient is created (`source = cce`, no PIN) and the notice is kept. It shows once the ID is seeded with a PIN |

- **Delivery id** (unique in `inbound_delivery`). It comes from the `x-cce-intelligence-delivery-id` header. If
  that is missing, it comes from the identifier with system `http://openphc.org/fhir/intelligence-delivery-id`.
  Failing both, it is `sha256:<hash of the body>`.
- **Patient.** The `http://openphc.org/fhir/patient-upid` identifier, taken from the recipient first and then the
  subject.
- **Notice.** Text from `payload[0].contentString`, the category code, and the `cce-severity`,
  `cce-intelligence-action-id`, `cce-protocol-step-id` and `cce-sla-status` extensions. Each known action id has a
  friendly title (`NoticeTitles`): the Stage 3 actions and the Sehati notices of the journey event contract. Any
  other action uses the payload text as its title.

## Web Push

- The push is sent after the delivery commits, on another thread (`@TransactionalEventListener(AFTER_COMMIT)` +
  `@Async`). So a `201` always means the notice is stored, and a slow push service never delays the adaptor.
- It uses VAPID (`nl.martijndwars:web-push` with BouncyCastle) and the `aes128gcm` encoding, with TTL 24 h and
  urgency high.
- Payload: `{"title", "body", "notificationId", "url": "/notices/{id}"}`. The service worker (`frontend/src/sw.ts`)
  shows it as a system notification. A click opens that notice.
- A failed push is logged and never fails the delivery. A `404`/`410` from the push service deletes that subscription.
  `push_sent_at` is set after the first accepted push.
- If there are no VAPID keys, the app still runs and stores notices, but sends no push. The inbox polls every 5 s
  either way (AD-9).
- Web Push needs a secure context. `http://localhost:8122` counts as one. A phone needs the harness HTTPS proxy
  (`https://<laptop LAN IP>:8443`), with its root CA trusted on the phone. On an iPhone, add Sehati to the Home
  Screen first: iOS only allows push for installed web apps.

## REST API for the PWA

| Endpoint | What |
|---|---|
| `POST /api/login` (form: `nationalId`, `pin`), `POST /api/logout` | Demo session sign-in (AD-10). A wrong PIN, an unknown ID or a placeholder patient gets `401` "Wrong national ID or PIN" |
| `GET /api/me` | National ID, name, unread count |
| `GET /api/notifications`, `GET /api/notifications/{id}` | The inbox (unread first, then newest) and one notice |
| `POST /api/notifications/{id}/read` | Marks the notice read, the first time only (opening a notice does this) |
| `GET /api/push/public-key` | The VAPID public key and whether push is on (open) |
| `POST` / `DELETE /api/push/subscription` | The browser's `PushSubscription.toJSON()` / `{endpoint}`. A browser that subscribes again takes the endpoint over for the signed-in patient |
| `GET /api/demo/timeline?nationalId=` | Each notice with `receivedAt`, `pushSentAt`, `readAt` and the delivery id (OKR-3 telemetry). It is open, for the presenter and `check-e04.sh` |

Errors are `application/problem+json`.

## Layout

- `backend/`: Spring Boot 4.2 on Java 21. Packages: `fhirin` (controller, `DeliveryService`,
  `CommunicationRequestMapper`), `push` (`PushSender`, `WebPushGateway`, `VapidProperties`, subscriptions),
  `domain` (`ShPatient`, `ShNotification`, `ShPushSubscription`, `InboundDelivery`, inbox) and `web` (REST,
  security, SPA fallback).
- Flyway owns the schema (`db/migration/V1__sehati.sql`). `db/demo` seeds `NID-SA-1001` … `NID-SA-1005`, with
  Raqeem's names and PIN `1234`. It runs only with `SEHATI_DEMO_SEED=true`.
- `frontend/`: Vite, React, TypeScript, TanStack Query, React Router and `vite-plugin-pwa` (`injectManifest`).
  Screens: sign-in, inbox (severity colour, relative time, 5 s refetch), notice detail, and an "Enable notifications"
  card. It has a manifest, icons, and a service worker for push and click. The inbox is online only: nothing is
  precached and there is no install banner.

## Configuration

| Variable | Default | What |
|---|---|---|
| `SEHATI_DB_URL` / `SEHATI_DB_USER` / `SEHATI_DB_PASSWORD` | `jdbc:postgresql://localhost:5442/sehati`, `sehati`, empty | PostgreSQL (the harness `raqeem-postgres` container holds the `sehati` database) |
| `SEHATI_DEMO_SEED` | `false` | Adds `db/demo` (five patients, PIN 1234) |
| `SEHATI_VAPID_PUBLIC_KEY` / `SEHATI_VAPID_PRIVATE_KEY` | empty (push off) | base64url raw P-256 keys. `saudi-demo-harness/demo/up.sh` writes a pair to its `.env` |
| `SEHATI_VAPID_SUBJECT` | `mailto:sehati-demo@example.com` | Contact in the VAPID token |
| `LOG_FORMAT` | `logstash` (JSON lines) | Set it empty for plain text |

## Build and run

```bash
cd backend && ./gradlew test --rerun           # tests (Docker needed: Testcontainers postgres:19); builds the PWA too
cd backend && ./gradlew test -PskipFrontend    # backend only
cd frontend && npm ci && npm run build         # PWA alone: dist/ with manifest.webmanifest and sw.js
cd backend && ./gradlew bootJar                # jar with the PWA; build/libs/sehati-app.jar
docker build -t sehati-app:local .             # node -> gradle -> temurin 21 JRE
```

In the demo, `saudi-demo-harness/demo/up.sh` builds and starts the app on `http://localhost:8122`.
