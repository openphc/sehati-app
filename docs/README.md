# Sehati documentation

Sehati is the patient app of the Saudi patient-journey demo. It is an installable web app (PWA) where a patient
signs in with their UPID and the shared PIN and reads the alerts CCE sends about their care. On the PHC referral
alert, the patient can book an appointment, which Sehati sends to Raqeem.

| Document | Read it for |
|---|---|
| [architecture.md](architecture.md) | How Sehati fits between CCE and Raqeem, the main flows, and the design decisions |
| [backend.md](backend.md) | The Spring Boot service: packages, data model, security, configuration, tests |
| [frontend.md](frontend.md) | The React PWA: screens, routing, API client, service worker and push, styling |
| [api.md](api.md) | Every HTTP endpoint, for the PWA and for CCE, with examples and error answers |
| [raqeem-integration.md](raqeem-integration.md) | The two calls Sehati makes to Raqeem, and what the Raqeem team still has to confirm |
| [deployment.md](deployment.md) | Running it locally, the plan for the dev k3s server, and troubleshooting |

Start with [architecture.md](architecture.md). The [repository README](../README.md) has the build commands.

## Status (22 Dec 2026)

- Built and tested locally (50 backend tests). Not deployed to dev yet.
- CCE delivers alerts straight to Sehati (`POST /sehati/fhir`); no receiver adaptor is needed.
- Sign-in reads patients from the Raqeem team's live API.
- Booking is built but switched off (`SEHATI_BOOKING_ENABLED=false`) until the Raqeem team confirms the endpoint.
