# Backend

Spring Boot 4.2 on Java 21, built with Gradle (Kotlin DSL). PostgreSQL with Flyway. HAPI FHIR 9.0.1 (R4
structures only) to parse deliveries and build bookings. Web Push with `nl.martijndwars:web-push` and BouncyCastle.

Code: `backend/src/main/java/org/openphc/demo/sehati/`.

## Packages

| Package | Classes | Job |
|---|---|---|
| `fhirin` | `FhirInController`, `DeliveryService`, `CommunicationRequestMapper`, `InboundTokenFilter`, `FhirCodes`, `FhirConfig`, `NotFhirException` | Receives CCE deliveries, makes them idempotent, turns a `CommunicationRequest` into a notice |
| `domain` | `ShPatient`, `ShNotification`, `ShBooking`, `ShPushSubscription`, `InboundDelivery` (+ repositories), `PatientRegistry`, `InboxService`, `BookingService`, `NoticeTitles`, `Notice`, `NotificationStored` | The data and the rules: sign-in against Raqeem, the inbox, bookings |
| `raqeem` | `RaqeemClient`, `RaqeemGateway`, `RaqeemConfig`, `RaqeemProperties` | The HTTP client for Raqeem (patient lookup, booking) |
| `push` | `PushSender`, `WebPushGateway`, `PushGateway`, `PushSubscriptionService`, `VapidProperties` | Sends a Web Push for each new notice; stores browser subscriptions |
| `web` | `InboxController`, `PushController`, `DemoController`, `SecurityConfig`, `ProblemHandler`, `ApiDtos`, `SpaController`, `SpaCacheConfig` | The REST API for the PWA, security, errors, serving the PWA |
| (root) | `SehatiApplication`, `DemoSeedConfig` | Startup; Flyway locations (adds the demo seed when asked) |

## How a delivery is handled

1. `InboundTokenFilter` (only when `SEHATI_INBOUND_TOKEN` is set) checks `Authorization: Bearer <token>` on `/fhir/**`
   and `/sehati/fhir/**` with a constant-time compare. Wrong or missing: `401` OperationOutcome, nothing stored.
2. `FhirInController` takes `POST /sehati/fhir` (type from the body) or `POST /sehati/fhir/{type}` (the older route
   through OpenHIM; the body still wins). The `/fhir` and `/fhir/{type}` forms are the same.
3. `DeliveryService.parse` reads the JSON with HAPI. Not FHIR R4 JSON: `400`. The delivery id is the
   `X-CCE-Intelligence-Delivery-Id` header, else the identifier with system
   `http://openphc.org/fhir/intelligence-delivery-id`, else `sha256:<body hash>`.
4. `DeliveryService.store` saves the `inbound_delivery` row and, for a `CommunicationRequest` with a
   `http://openphc.org/fhir/patient-upid` identifier (recipient first, then subject), a notice. An unknown UPID gets a
   placeholder patient (`source = cce`). A delivery id seen before answers `200` and stores nothing.
5. `CommunicationRequestMapper` fills the notice: text from `payload[0].contentString`; category; the `cce-severity`,
   `cce-intelligence-action-id`, `cce-protocol-step-id` and `cce-sla-status` extensions; priority; `authoredOn`.
   `NoticeTitles.title(text)` makes the title: the text itself, cut at 200 characters, or "New notice from your care
   team" when there is none.
6. After the commit, `PushSender` (`@TransactionalEventListener(AFTER_COMMIT)` + `@Async`) sends the push to each of
   the patient's subscriptions: VAPID, `aes128gcm` encoding, TTL 24 h, urgency high. A `404`/`410` from the push
   service deletes that subscription. A failed push never fails the delivery. `push_sent_at` is set after the first
   accepted push. Without VAPID keys, notices are stored but no push is sent.

## Sign-in

`SecurityConfig` uses Spring Security form login on `POST /api/login` (form fields `nationalId` = the UPID, `pin`).

- `SignInFormatFilter` answers `400` with field errors for a malformed request.
- The `patientSignIn` provider checks the shared PIN first (constant-time), so a wrong PIN never reaches Raqeem.
- `PatientRegistry.signIn` then finds the patient locally (as typed, then upper and lower case) and asks Raqeem:
  - `Found`: create or refresh name, gender, birth date, phone; clear `withdrawn_at`.
  - `NotFound` (empty bundle, `404`, `410`): set `withdrawn_at`, delete push subscriptions, refuse.
  - `Unavailable` (any other error): a known patient signs in with Sehati's copy; anyone else gets `503`.
  - No Raqeem configured: local patients only.
- Success is `204` with the `SEHATI_SESSION` cookie (12 h, in memory). The cookie has its own name because browsers
  share cookies across ports on `localhost`.

## Bookings

`BookingService.book(nationalId, noticeId, date)`:

- The notice must be bookable: its action id is in `SEHATI_BOOKING_ACTION_IDS`. Otherwise `409`.
- The date must be from today to one year ahead, in `Asia/Riyadh`. Otherwise `400`.
- One booking per notice. A booking already `SENT` gives `409`. `FAILED` and `NOT_SENT` can be sent again, with a
  new date if the patient picks one.
- Booking switched off: saved as `NOT_SENT`, nothing sent.
- Switched on: the booking is saved, then `RaqeemClient.book` sends the `ServiceRequest` outside the transaction, and
  the result (`SENT` or `FAILED`, HTTP status, error text, attempts) is saved in a second transaction.

The request is described in [raqeem-integration.md](raqeem-integration.md).

## Data model

Flyway owns the schema (`db/migration`). Hibernate only validates it (`ddl-auto: validate`).

| Table | What | Key columns |
|---|---|---|
| `sh_patient` | The thin registry | `national_id` (UPID, unique), `given_name`, `family_name`, `gender`, `birth_date`, `phone`, `source` (`seed`, `cce`, `raqeem`), `synced_at`, `withdrawn_at` |
| `inbound_delivery` | Every delivery, as received | `delivery_id` (unique), `resource_type`, `national_id`, `payload` (raw JSON), `received_at` |
| `sh_notification` | A notice in a patient's inbox | `patient_id`, `delivery_id` (unique), `title`, `body`, `category`, `severity`, `priority`, `action_id`, `step_id`, `sla_status`, `authored_on`, `received_at`, `push_sent_at`, `read_at` |
| `sh_push_subscription` | A browser's push subscription | `patient_id`, `endpoint` (unique), `p256dh`, `auth`, `user_agent` |
| `sh_booking` | One booking per notice | `notification_id` (unique), `patient_id`, `preferred_date`, `status`, `attempts`, `http_status`, `error`, `sent_at` |

Migrations: `V1__sehati.sql` (first four tables), `V2__raqeem_registry_and_booking.sql` (patient details and
`sh_booking`). `db/demo/V1000__demo_seed.sql` adds five demo patients `NID-SA-1001` … `NID-SA-1005`, only with
`SEHATI_DEMO_SEED=true`; Flyway then runs with out-of-order on, because later schema migrations have lower numbers.

## Errors

- `/api/**`: RFC 9457 `application/problem+json` (`ProblemHandler`): `400` validation and bad dates, `401` not signed
  in or wrong sign-in, `404` unknown notice, `409` booking conflict or a lost unique-key race, `503` Raqeem unreachable
  at sign-in.
- `/sehati/fhir`: FHIR `OperationOutcome` (`201`/`200` information, `400` structure, `401` login).

## Configuration

All settings are environment variables (see `application.yml`).

| Variable | Default | What |
|---|---|---|
| `SEHATI_DB_URL`, `SEHATI_DB_USER`, `SEHATI_DB_PASSWORD` | `jdbc:postgresql://localhost:5442/sehati`, `sehati`, empty | PostgreSQL |
| `SERVER_PORT` | `8080` | HTTP port |
| `SEHATI_BASE_PATH` | empty (served at `/`) | A sub-path such as `/sehati`: the PWA, `/api` and `fhir-in` all move under it, and `index.html` gets a matching `<base href>` (dev: `https://api.cce.mdtlabs.org/sehati/`) |
| `SEHATI_DEMO_SEED` | `false` | Add the five demo patients |
| `SEHATI_PIN` | `1234` | The shared PIN |
| `SEHATI_INBOUND_TOKEN` | empty (open) | Bearer token CCE must send. **Set it whenever Sehati is reachable from outside** |
| `SEHATI_RAQEEM_BASE_URL` | empty (no Raqeem) | Raqeem's FHIR base URL |
| `SEHATI_RAQEEM_API_KEY`, `SEHATI_RAQEEM_API_SECRET` | empty | Sent as `Authorization: token <key>:<secret>` |
| `SEHATI_RAQEEM_BEARER_TOKEN` | empty | Used when no API key is set: `Authorization: Bearer <token>` (local stand-in Raqeem) |
| `SEHATI_RAQEEM_AUTH_HEADER` | `Authorization` | Header that carries the credentials |
| `SEHATI_RAQEEM_TIMEOUT` | `10s` | Connect and read timeout per Raqeem call |
| `SEHATI_RAQEEM_PATIENT_PATH` | `/Patient?identifier={upid}` | Sign-in lookup, `{upid}` replaced (encoded). A search (Bundle) or a read such as `/Patient/{upid}` (Patient) |
| `SEHATI_RAQEEM_UPID_TYPE` | `UPID` | Identifier type code of Raqeem's UPID; also put on the booking's subject |
| `SEHATI_BOOKING_ENABLED` | `false` | Send bookings to Raqeem |
| `SEHATI_BOOKING_ACTION_IDS` | `phc-referral-sehati` | Action ids whose notices get **Book appointment** (comma-separated) |
| `SEHATI_BOOKING_PERFORMER` | empty | Raqeem's PHC code (`performer.identifier.value`); left out when empty |
| `SEHATI_BOOKING_REQUESTER` | `Patient via Sehati` | `requester.display` |
| `SEHATI_BOOKING_PATH` | `/ServiceRequest` | Where the booking is POSTed |
| `SEHATI_BOOKING_SOURCE_EVENT_HEADER` | `X-Source-Event-Id` | Header for the booking's event id; empty: not sent |
| `SEHATI_BOOKING_CORRELATION_HEADER` | `X-Correlation-Id` | Header for the notice's CCE delivery id; empty: not sent |
| `SEHATI_BOOKING_CATEGORY` | `http://snomed.info/sct\|3457005\|Patient referral` | The booking's `category`, as `system\|code\|display` |
| `SEHATI_BOOKING_REASON` | `Appointment booked by the patient in Sehati` | `reasonCode.text`; empty: none |
| `SEHATI_VAPID_PUBLIC_KEY`, `SEHATI_VAPID_PRIVATE_KEY` | empty (push off) | base64url raw P-256 key pair |
| `SEHATI_VAPID_SUBJECT` | `mailto:sehati-demo@example.com` | Contact in the VAPID token |
| `LOG_FORMAT` | `logstash` (JSON lines) | Empty for plain text |

To generate a VAPID pair, use any Web Push tool (for example `npx web-push generate-vapid-keys`). Changing the keys
makes every existing browser subscription useless; patients have to enable notifications again.

## Tests

```bash
cd backend
./gradlew test -PskipFrontend   # backend only; Docker is needed (Testcontainers postgres:19)
./gradlew test                  # also builds the PWA first
./gradlew test -PskipFrontend -PpgImage=postgres:16   # against another PostgreSQL (dev's host runs 16)
```

| Test | Covers |
|---|---|
| `FhirInTest` | Deliveries: new, repeat, bad JSON, non-`CommunicationRequest`, unknown patient, untyped path |
| `DirectDeliveryTest` | Direct delivery with the inbound token: right, wrong and missing token |
| `CommunicationRequestMapperTest` | Reading a real CCE delivery; titles from the text |
| `PushSenderTest`, `WebPushGatewayTest` | Push after commit, payload, dead subscriptions |
| `SignInTest`, `RaqeemSignInTest` | Shared PIN; found, withdrawn and unreachable Raqeem |
| `RaqeemClientTest` | The HTTP calls to Raqeem (mock server) |
| `BookingTest` | Bookable notices, date rules, sent, failed and switched-off bookings |
| `MarkAllReadTest` | Mark all as read, only for the signed-in patient |

`IntegrationTest` is the base class: a Postgres container, MockMvc, and mocked `PushGateway` and `RaqeemGateway`.

## Common changes

| To | Do |
|---|---|
| Add or reword an alert | Change the protocol in CCE. Nothing in Sehati |
| Put **Book appointment** on another alert | Add its action id to `SEHATI_BOOKING_ACTION_IDS` |
| Change a Raqeem path, header name, category, reason or UPID type | The `SEHATI_RAQEEM_*` / `SEHATI_BOOKING_*` settings. No code change |
| Change the booking's structure (fields, date placement) or a non-FHIR answer | `BookingService.serviceRequest` and `RaqeemClient`, plus `BookingTest` and `RaqeemClientTest` |
| Add a column | New Flyway migration `V3__...sql`, then the entity. Never edit an applied migration |
