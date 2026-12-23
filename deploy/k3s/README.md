# Sehati on the dev k3s server

Sehati runs in its own `sehati` namespace and is served at **https://api.cce.mdtlabs.org/sehati/**. It is applied
by hand with `kubectl`; it is not part of the deploy-scripts repo, and a CCE redeploy does not touch it.

| File | What |
|---|---|
| `namespace.yaml` | The `sehati` namespace |
| `deployment.yaml` | One pod (`ghcr.io/openphc/sehati-app:vN`) and its Service on port 8080 |
| `ingress.yaml` | `api.cce.mdtlabs.org` path `/sehati` (Traefik, the host's Let's Encrypt certificate) |
| `kustomization.yaml` | All three, for `kubectl apply -k` |
| `cce-patient-app-adaptor.sql` | Points CCE's `PATIENT_APP` destination at Sehati, in-cluster |

Nothing secret is in these files: passwords, tokens and keys go in the `sehati-secrets` Secret (step 2).

## Before

- The image exists: a push to `demo` runs `.github/workflows/BuildAndPushGHCR.yml` and pushes
  `ghcr.io/openphc/sehati-app:vN`. The package must be **public** (dev has no image-pull secret), like the CCE images.
- The tag in `deployment.yaml` is the `vN` to deploy.

## 1. Database (on the dev host)

A `sehati` database and role on the host PostgreSQL (the one ccedb uses). Pods reach it already (`pg_hba.conf` allows
the k3s networks for every database).

```bash
SEHATI_DB_PASSWORD=$(openssl rand -hex 24)    # keep it for step 2
sudo -u postgres psql -v pw="$SEHATI_DB_PASSWORD" <<'SQL'
CREATE ROLE sehati LOGIN PASSWORD :'pw';
CREATE DATABASE sehati OWNER sehati;
REVOKE CONNECT ON DATABASE sehati FROM PUBLIC;
SQL
```

Flyway creates the tables when Sehati first starts.

## 2. Namespace and Secret

```bash
sudo kubectl apply -f namespace.yaml
sudo kubectl -n sehati create secret generic sehati-secrets \
  --from-literal=SEHATI_DB_PASSWORD="$SEHATI_DB_PASSWORD" \
  --from-literal=SEHATI_INBOUND_TOKEN="$(openssl rand -hex 32)" \
  --from-literal=SEHATI_RAQEEM_BASE_URL='<Raqeem FHIR base URL>' \
  --from-literal=SEHATI_RAQEEM_API_KEY='<key>' \
  --from-literal=SEHATI_RAQEEM_API_SECRET='<secret>' \
  --from-literal=SEHATI_VAPID_PUBLIC_KEY='<public>' \
  --from-literal=SEHATI_VAPID_PRIVATE_KEY='<private>'
```

- VAPID keys: any Web Push tool, for example `npx web-push generate-vapid-keys`. Keep them stable: new keys make
  every patient enable notifications again.
- Any other `SEHATI_*` setting (see `docs/backend.md`) can be added to this Secret too.

## 3. Apply

```bash
sudo kubectl apply -k .            # or: -f namespace.yaml -f deployment.yaml -f ingress.yaml
sudo kubectl -n sehati rollout status deploy/sehati
curl -s https://api.cce.mdtlabs.org/sehati/api/push/public-key     # {"publicKey":"…","enabled":true}
```

Then open https://api.cce.mdtlabs.org/sehati/ and sign in with a UPID that Raqeem returns and PIN 1234.

## 4. Connect CCE

1. In `cce-patient-app-adaptor.sql`, replace `<SEHATI_INBOUND_TOKEN>` with the value in the Secret
   (`sudo kubectl -n sehati get secret sehati-secrets -o jsonpath='{.data.SEHATI_INBOUND_TOKEN}' | base64 -d`).
2. Run it against ccedb: `sudo -u postgres psql -d ccedb -f cce-patient-app-adaptor.sql`.
3. Let intelligence connect to Sehati. Dev limits where `cce-intelligence-service` may connect
   (network policies in `cce-dev`), so add Sehati to that list. This adds one policy and changes none of the others:
   `sudo kubectl apply -f cce-intelligence-egress.yaml`. Without it the call is refused.
4. Restart the CCE intelligence service so it reads the new destination:
   `sudo kubectl -n cce-dev rollout restart deploy/cce-intelligence-service`.
5. Check from the intelligence pod (it has `wget`, not `curl`): no token gives 401; the right token with `{}` gives 400.
6. CCE only sends to Sehati for protocols with `PATIENT_APP` actions: the journey protocol must be loaded on dev.

CCE then POSTs to `http://sehati.sehati.svc.cluster.local:8080/sehati/fhir` inside the cluster, with the bearer token.

## Later

| To | Do |
|---|---|
| Roll out a new image | `sudo kubectl -n sehati set image deploy/sehati sehati=ghcr.io/openphc/sehati-app:vN` (and update the tag here) |
| Change a setting | Edit the Secret (or the env in `deployment.yaml`), then `sudo kubectl -n sehati rollout restart deploy/sehati` |
| Turn booking on | Set `SEHATI_BOOKING_ENABLED` to `true` in `deployment.yaml` (plus `SEHATI_BOOKING_PERFORMER` and any changed Raqeem setting in the Secret), apply, restart |
| Logs | `sudo kubectl -n sehati logs deploy/sehati -f` |
| Remove it all | Delete the two ccedb rows (mapping first), `sudo kubectl -n cce-dev delete networkpolicy intelligence-to-sehati`, `sudo kubectl delete ns sehati`, `DROP DATABASE sehati; DROP ROLE sehati;` |
