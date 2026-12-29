# Sehati app (demo)

The patient app of the Saudi patient-journey demo: a mobile-first, installable PWA. A patient signs in with their
**mobile number or UPID and the shared PIN** (`1234`), reads the alerts CCE sends about their care (referrals,
results, medicines, reminders), gets a Web Push for each new one, and can **book the referral visit** from the PHC
referral alert. A family sharing one mobile number picks whose notices to view.

Raqeem (the PHC system, built by another team) is the source of truth for patients; Sehati re-reads the patient at
every sign-in. CCE delivers alerts straight to Sehati, with no receiver adaptor.

```text
alerts:   CCE intelligence -> POST /sehati/fhir (Bearer token) -> sehati-app -> Web Push -> patient's browser
sign-in:  sehati-app -> Raqeem  GET  {base}/Patient?identifier=<UPID>   or   GET {base}/Patient?phone=<digits>
booking:  sehati-app -> Raqeem  GET  {base}/Location, POST {base}/Appointment, GET {base}/Appointment?based-on=…
          (booking switched off by default: SEHATI_BOOKING_ENABLED)
```

## Documentation

| | |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Context, flows, the 10 alerts, design decisions |
| [docs/backend.md](docs/backend.md) | Spring Boot service, data model, security, configuration, tests |
| [docs/frontend.md](docs/frontend.md) | React PWA, screens, push, caching |
| [docs/api.md](docs/api.md) | Endpoints for CCE and for the PWA |
| [docs/raqeem-integration.md](docs/raqeem-integration.md) | Calls to Raqeem (sign-in by phone or UPID, facilities, Appointment booking) and open questions |
| [docs/deployment.md](docs/deployment.md) | Local run, dev k3s plan, troubleshooting |

## Configuration

Environment variables; the full table is in [docs/backend.md](docs/backend.md#configuration). The ones for Raqeem:

| Variable | Default | What |
|---|---|---|
| `SEHATI_RAQEEM_BASE_URL`, `SEHATI_RAQEEM_API_KEY`, `SEHATI_RAQEEM_API_SECRET` | empty | Raqeem's FHIR base and Frappe API key (keep the key out of the repo) |
| `SEHATI_RAQEEM_PATIENT_PATH` | `/Patient?identifier={upid}` | Sign-in by UPID |
| `SEHATI_RAQEEM_PATIENT_PHONE_PATH` | `/Patient?phone={phone}` | Sign-in by mobile number |
| `SEHATI_BOOKING_ENABLED` | `false` | Send bookings to Raqeem |
| `SEHATI_BOOKING_PATH` | `/Appointment` | Where the booking is POSTed |
| `SEHATI_BOOKING_ZONE`, `SEHATI_BOOKING_TIME` | `Asia/Kolkata`, `10:30` | Site time zone and the time put on the requested day |
| `SEHATI_BOOKING_FACILITIES_PATH` | `/Location?_count=50` | Facility list |
| `SEHATI_BOOKING_APPOINTMENTS_PATH` | `/Appointment?based-on=ServiceRequest/{referral}` | Read-back of what was booked |

## Build and run

```bash
cd backend && ./gradlew test                   # tests (Docker needed: Testcontainers postgres:19); builds the PWA too
cd backend && ./gradlew test -PskipFrontend    # backend only
cd frontend && npm ci && npm run build         # PWA alone (dist/)
cd backend && ./gradlew bootJar                # jar with the PWA: build/libs/sehati-app.jar
docker build -t sehati-app:local .             # image
```

In the demo, `saudi-demo-harness/demo/up.sh` builds and starts the app on `http://localhost:8122`.

Stack: Spring Boot 4.2 on Java 21, PostgreSQL + Flyway, HAPI FHIR R4; Vite, React 19, TypeScript, TanStack Query,
`vite-plugin-pwa`.
