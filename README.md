# Sehati app (demo)

The patient app of the Saudi patient-journey demo: a mobile-first, installable PWA. A patient signs in with their
**UPID and the shared PIN** (`1234`), reads the alerts CCE sends about their care (referrals, results, medicines,
reminders), gets a Web Push for each new one, and can **book an appointment** from the PHC referral alert.

Raqeem (the PHC system, built by another team) is the source of truth for patients; Sehati re-reads the patient at
every sign-in. CCE delivers alerts straight to Sehati, with no receiver adaptor.

```text
alerts:   CCE intelligence -> POST /sehati/fhir (Bearer token) -> sehati-app -> Web Push -> patient's browser
sign-in:  sehati-app -> Raqeem  GET  {base}/Patient?identifier=<UPID>
booking:  sehati-app -> Raqeem  POST {base}/ServiceRequest   (switched off until the Raqeem team confirms it)
```

## Documentation

| | |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Context, flows, the 10 alerts, design decisions |
| [docs/backend.md](docs/backend.md) | Spring Boot service, data model, security, configuration, tests |
| [docs/frontend.md](docs/frontend.md) | React PWA, screens, push, caching |
| [docs/api.md](docs/api.md) | Endpoints for CCE and for the PWA |
| [docs/raqeem-integration.md](docs/raqeem-integration.md) | Calls to Raqeem and open questions |
| [docs/deployment.md](docs/deployment.md) | Local run, dev k3s plan, troubleshooting |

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
