# Deployment

## Build

```bash
docker build -t sehati-app:<version> .   # Node builds the PWA -> Gradle builds the jar -> Temurin 21 JRE image
```

The image runs `java -jar /app/app.jar` on port 8080 and needs a PostgreSQL database. Flyway creates the schema at
startup. Without Docker: `cd backend && ./gradlew bootJar` gives `build/libs/sehati-app.jar` with the PWA inside.

## Local (demo harness)

`saudi-demo-harness/demo/up.sh` builds and starts Sehati with the rest of the demo, on `http://localhost:8122`.

| Mode | Command | Sign-in reads patients from |
|---|---|---|
| Stand-in (default) | `demo/up.sh` | The local stand-in Raqeem (`raqeem-app`) |
| Their Raqeem | `SEHATI_RAQEEM=ext demo/up.sh` | The Raqeem team's dev API (`compose/sehati.ext-raqeem.yml`; URL, key and secret from the harness `.env`) |

To rebuild only Sehati in the "their Raqeem" mode:

```bash
cd saudi-demo-harness
docker compose -f compose/docker-compose.saudi.yml -f compose/sehati.ext-raqeem.yml --env-file .env \
  up -d --build --wait sehati-app
```

- The database is `sehati` in the harness `raqeem-postgres` container.
- CCE (the `cce-local` stack) delivers straight to `http://sehati-app:8080/sehati/fhir`; both are on the
  `cce-local_default` Docker network. `SEHATI_INBOUND_TOKEN` is empty locally, so `fhir-in` is open.
- Phones: `https://<laptop LAN IP>:8443` (the `sehati-https` Caddy proxy), with its root CA trusted on the phone.

## Dev server (k3s)

Sehati runs in its own `sehati` namespace at **https://api.cce.mdtlabs.org/sehati/** (`SEHATI_BASE_PATH=/sehati`),
applied by hand with `kubectl`. The manifests and the step-by-step guide are in
[`deploy/k3s/`](../deploy/k3s/README.md). Nothing changes in the deploy-scripts repo, and a CCE redeploy does not touch
Sehati (deploy-scripts applies its overlay without pruning and does not seed receiver adaptors).

| Piece | How |
|---|---|
| Image | `ghcr.io/openphc/sehati-app:vN` from the GitHub workflow (below), a fixed `vN` tag |
| Database | `sehati` database and role on the host PostgreSQL (16; the tests also pass on 16) |
| Secret | `sehati-secrets`: DB password, inbound token, Raqeem URL/key/secret, VAPID keys |
| Public URL | Ingress on the existing `api.cce.mdtlabs.org` host, path `/sehati`, Traefik + the host's certificate. No DNS change |
| CCE wiring | New `PATIENT_APP` receiver adaptor in dev's ccedb, in-cluster: `http://sehati.sehati.svc.cluster.local:8080/sehati/fhir` with the bearer token (`deploy/k3s/cce-patient-app-adaptor.sql`); the journey protocol loaded on dev |

Check that a pod can reach the Raqeem team's API over HTTPS; sign-in depends on it.

### Image from GHCR

`.github/workflows/BuildAndPushGHCR.yml` runs on every push to `demo` (and by hand): it builds the PWA, runs the tests,
builds the image from the Dockerfile and pushes `ghcr.io/openphc/sehati-app:vN` (the next number) and `:latest`. A
fork pushes to its own account instead. It is the same scheme as the CCE services' demo line, without their
`trigger-deploy` job: deploy-scripts does not deploy Sehati.

On dev, use the `vN` tag in the Deployment (not `latest`), so a rollout is a deliberate tag change. If the package is
private, dev needs an image-pull secret for `ghcr.io`; making the package public (like the CCE images) avoids that.
Loading an image by hand with `k3s ctr images import` still works as a fallback.

## Turning booking on

When Raqeem's inbound is switched on for Sehati's key (see [raqeem-integration.md](raqeem-integration.md)): set
`SEHATI_BOOKING_ENABLED=true` (and, if needed, `SEHATI_BOOKING_ZONE`), restart.
Patients can then send saved bookings with **Send again**. A referral notice is bookable only when CCE names the
referral in `CommunicationRequest.about`.

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| "Wrong patient ID or PIN" for a real patient | Raqeem does not return that UPID (no UPID, or sharing set to No), or Sehati points at the stand-in Raqeem instead of theirs |
| Sign-in `503` | Raqeem unreachable or refusing the key, and Sehati has not seen the patient before. Logs: `Raqeem` |
| Alerts never arrive | CCE's `PATIENT_APP` receiver_adaptor address or token is wrong (Sehati logs `Delivery refused (401)`), or the protocol's action did not fire (check Insights) |
| Alert arrives, no push | No subscription for the patient (enable notifications again), no VAPID keys, or not HTTPS. Logs: `No push subscription` |
| Old screen after a release | The browser kept the old page. One hard reload (Ctrl+Shift+R); the page is sent `no-cache` since 22 Dec 2026, so it does not recur |
| Signed out after a restart | Sessions are in memory, by design |
| Two local apps sign each other out | Both used `JSESSIONID` on localhost; Sehati uses `SEHATI_SESSION` |

Logs are JSON lines (`LOG_FORMAT=logstash`); set `LOG_FORMAT=` for plain text.
