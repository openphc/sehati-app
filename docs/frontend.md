# Frontend

A mobile-first PWA: Vite 8, React 19, TypeScript, TanStack Query 5, React Router 8 and `vite-plugin-pwa`
(`injectManifest`, custom service worker). No UI library; one stylesheet.

Code: `frontend/`. The production build is bundled into the backend jar and served from the same origin.

## Files

| File | What |
|---|---|
| `src/main.tsx` | Query client (no retries, refetch on focus; a `401` sends the app back to sign-in), router, service worker registration |
| `src/App.tsx` | Loads `/api/me`, picks signed-in or signed-out routes (or the "Who are you viewing?" page), top bar with the patient switcher and sign-out, listens to messages from the service worker |
| `src/api.ts` | Typed client for the REST API (`fetch`, same origin, session cookie); turns problem+json into `ApiError` |
| `src/push.ts` | Service worker registration, push state, enable/disable push, re-sending the subscription after sign-in |
| `src/sw.ts` | The service worker: shows each push as a system notification and opens the notice on click |
| `src/format.ts` | Labels and formatting: severity (`medium` → "Notice"), category, relative time, dates, a time in the booking zone |
| `src/profiles.ts` | Switching the patient being viewed (drops the previous patient's cached data) |
| `src/pages/LoginPage.tsx` | Sign-in with a mobile number or patient ID, and the PIN |
| `src/pages/ChooseProfilePage.tsx` | "Who are you viewing?": after signing in with a number several patients share |
| `src/components/PatientSwitcher.tsx` | The top bar's patient dropdown (only when the account has several) |
| `src/pages/InboxPage.tsx` | The inbox |
| `src/pages/NoticePage.tsx` | One notice; marks it read; shows the booking form when bookable |
| `src/components/BookAppointment.tsx` | Facility dropdown, day picker (tomorrow to 14 days ahead), booking status, the booked appointment |
| `src/components/EnableNotifications.tsx` | Card that asks for notification permission and subscribes |
| `src/styles.css` | All styles (CSS variables at the top) |
| `vite.config.ts` | PWA manifest and service worker build; dev server proxy |
| `public/` | Favicon and app icons (192, 512, maskable, Apple touch, badge) |

## Screens and routes

| Route | Screen | Notes |
|---|---|---|
| `/login` | Sign-in | One field, "Mobile number or patient ID" (no sample value shown), and the PIN. Remembers the last one typed in `localStorage` (`sehati.patientId`); `/login?upid=<UPID>` fills it in. Shows the demo PIN hint |
| any (signed in, `chosen` false) | Who are you viewing? | The account's patients (name, unread count); picking one opens their inbox. Shown after signing in with a number several patients share |
| `/` | Inbox | Unread first, then newest. Severity colour on the left edge, category and severity label, relative time. "N new" badge and **Mark all as read**. Refetches every 5 s |
| `/notices/:id` | Notice | Title, body (hidden when it repeats the title), received, read, care step. Opening it marks it read. **Book appointment** form on bookable notices: facility (only those Raqeem lists; preselected when there is just one) and day; after sending, "Booking received, confirming…" and then "Booked: <time in the booking zone> · <doctor> · <facility>". A referral notice without a referral id says "This referral can't be booked from Sehati yet" |

Signed out, every route goes to `/login`. The backend serves `index.html` for `/login`, `/notices` and
`/notices/{id}` (`SpaController`), so a reload on any route works.

## Data fetching

TanStack Query with two keys:

| Key | Source | Refreshed when |
|---|---|---|
| `['me']` | `GET /api/me` (selected patient, unread count, the account's patients) | Sign-in/out, a push arrives, a notice is read, another patient picked |
| `['notifications']` | `GET /api/notifications` | Every 5 s on the inbox, a push arrives, read or mark-all-read, a booking; dropped when another patient is picked |
| `['facilities']` | `GET /api/facilities` | Kept 5 minutes; only while a booking form is shown |

Mutations (`markRead`, `markAllRead`, `book`) invalidate both keys. The service worker posts a `sehati-notice`
message when a push arrives while the app is open, so the inbox refreshes at once instead of at the next poll.

## Push notifications

1. `registerServiceWorker` registers `/sw.js` (scope `/`) on secure origins.
2. `EnableNotifications` shows the state from `pushState()`: `on`, `off`, `denied`, `server-off` (no VAPID keys),
   `unsupported` (for example iOS Safari outside an installed app) or `insecure` (not HTTPS).
3. **Enable** (must be a click) asks for permission, subscribes with the server's VAPID public key and posts the
   subscription to `/api/push/subscription`. If the server's key changed, the old subscription is dropped first.
4. After sign-in, `syncSubscription` re-sends an existing subscription, so a shared browser gets the newly
   signed-in account's pushes: every patient on it (a family on one number), each push naming the patient. Sign-out calls `detachPush` and deletes the subscription on the server.
5. `sw.ts` shows each push (`title`, `body`, badge icon) and, on click, focuses an open Sehati window and navigates to
   the notice, or opens a new one.

Web Push needs a secure context: `http://localhost` counts, a phone needs HTTPS. On iPhone, the app must be added to
the Home Screen first.

## Base path

The same build runs at `/` (locally) or under a sub-path such as `/sehati/` (dev). The backend writes the base into
`index.html` as `<base href>` (`SEHATI_BASE_PATH`), and the app follows it (`src/base.ts`):

- the build uses relative URLs (`base: './'` in `vite.config.ts`): assets, icons, manifest link;
- API calls go to `<base>api/...`; the router's `basename` is the base without its trailing slash;
- the service worker is `<base>sw.js` with scope `<base>`; its icons and default URL come from that scope;
- the manifest's `start_url` and `scope` are `.`, so the installed app opens under the base;
- push links from the backend include the base; the app strips it before navigating.

## PWA and caching

- The manifest makes Sehati installable (standalone, portrait, theme `#0d6e5a`).
- The service worker caches nothing: the inbox is online only, by design.
- The backend sends `Cache-Control: no-cache` for the page (`/`, `index.html` and the app routes; `SpaCacheConfig`),
  so a browser always picks up a new release. The JS and CSS bundles have content-hashed names.

## Styling

`styles.css` defines colours as CSS variables (`--brand`, `--ink`, `--muted`, `--line`, `--bg`, `--card`). Severity
classes on cards: `sev-high` (orange, "Important"), `sev-medium` (green, "Notice"), `sev-low` (grey, "Info"),
`sev-critical` ("Urgent"). The layout is a single column sized for phones; on a desktop it is centred.

## Develop

```bash
cd frontend
npm ci
npm run dev        # Vite on http://localhost:5174, /api proxied to the backend on :8080
npm run build      # type-check app and service worker, then build dist/
```

Run the backend on `:8080` for `npm run dev` (for example `./gradlew bootRun -PskipFrontend` with the database
variables set). There are no frontend unit tests; the backend tests cover the API the PWA uses.

## Known gaps

- English only; no Arabic or right-to-left layout yet.
- No frontend unit tests (see above).
