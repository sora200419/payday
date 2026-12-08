# PayDay

A creator revenue-share app. A platform admin pays out creators' earnings in one batch through the PayPal Payouts API (sandbox); creators see their earnings in a Flutter app and get a Firebase Cloud Messaging push when they are paid.

Monorepo: `backend/` (Java 21, Spring Boot 4, MySQL 8, Flyway) and `mobile/` (Flutter, Firebase).

## What works now
- Sign-in (slice 1): the Flutter app signs in with Firebase email + password (accounts are created in the Firebase console; no in-app sign-up) and shows who the backend says you are.
- The backend trusts only a Firebase ID token verified with the Admin SDK, including the revocation and disabled-account check. ADMIN is decided on every request from the `ADMIN_FIREBASE_UIDS` allowlist; everyone else is CREATOR.
- Earnings (slice 2a, backend only): an admin records an earning for a creator through the API (idempotent by `reference`); a creator reads only their own earnings and totals. The app screen comes in slice 2b.
- `GET /actuator/health` (only health exposed, no details).
- CI: backend `./mvnw verify` (tests against a real MySQL 8.4 container), mobile `flutter analyze` + `flutter test`.

## API
Every `/api` call needs `Authorization: Bearer <Firebase ID token>`. Errors always look like `{ "error": { "code": "SNAKE_CASE", "message": "..." } }`.

| Route | Who | 200 | Errors |
| --- | --- | --- | --- |
| `GET /api/me` | any signed-in user | `{ "id": 1, "email": "a@example.com", "role": "CREATOR" }` | 401 `UNAUTHENTICATED` / `TOKEN_INVALID` / `TOKEN_EXPIRED` / `TOKEN_REVOKED` / `USER_DISABLED`; 503 `AUTH_UNAVAILABLE` (Firebase could not be reached) or `SERVICE_UNAVAILABLE` (database unreachable) |
| `GET /api/admin/users` | ADMIN | `[{ "id", "email": "a***@example.com", "role", "createdAt" }]` (emails masked) | as above, plus 403 `FORBIDDEN` |
| `POST /api/admin/earnings` `{ "creatorId", "reference", "period": "2026-01", "amount": "12.50", "currency": "USD", "note"? }` | ADMIN | 201 new, or 200 when the identical request was already recorded: `{ "id", "creatorId", "reference", "period", "amount": "12.50", "currency", "status": "UNPAID", "note", "createdBy", "createdAt" }`. **The admin view includes `createdBy` (the admin's user id); the creator view does not.** `amount` must be a JSON string (never a number) | 400 `BAD_REQUEST` (unreadable body, unknown or duplicate field, wrong JSON type) / `VALIDATION_FAILED` (with `"field"`), 409 `EARNING_CONFLICT` (same reference, different content), 422 `CREATOR_NOT_FOUND`, 503 `SERVICE_UNAVAILABLE` (database failure; a deadlock or lock timeout is retried once first). Whether the earning was stored may be unknown; sending the identical request again is safe (it answers 200 with the stored row if it was) |
| `GET /api/admin/earnings?creatorId=` | ADMIN | `{ "items": [admin view] }`, optional filter | 400 `BAD_REQUEST` (non-numeric `creatorId`); 403 `FORBIDDEN`; 503 `SERVICE_UNAVAILABLE` (database unavailable) |
| `GET /api/me/earnings` | any signed-in user | `{ "items": [{ "id", "period", "amount", "currency", "status", "note", "createdAt" }], "totals": { "unpaid": "0.00", "paid": "0.00", "currency": "USD" } }`, own earnings only, newest period first | as `/api/me` |
| `GET /actuator/health` | anyone | `{"groups":["liveness","readiness"],"status":"UP"}` | — |

## Run it
Requirements: JDK 21+, Docker, Flutter 3.29.

```bash
# backend tests (starts a MySQL container via Testcontainers)
cd backend && ./mvnw verify

# backend dev server with a throwaway MySQL container and a FAKE token verifier (test classpath only):
# tokens look like ok:<uid>:<email>; anything else is rejected
cd backend && ./mvnw spring-boot:test-run
curl http://localhost:8080/actuator/health
curl -H "Authorization: Bearer ok:demo-uid:demo@example.com" http://localhost:8080/api/me

# earnings with the fake verifier: start the dev server with an admin uid
#   cd backend && ADMIN_FIREBASE_UIDS=demo-admin ./mvnw spring-boot:test-run
# the creator's id comes from the /api/me response above ("id"); test-run uses the tests' fixed clock
# (2026-01-15), so "period" can be at most 2026-01 there
curl -X POST http://localhost:8080/api/admin/earnings \
  -H "Authorization: Bearer ok:demo-admin" -H "Content-Type: application/json" \
  -d '{"creatorId": 1, "reference": "2026-01-ads", "period": "2026-01", "amount": "12.50", "currency": "USD"}'
curl -H "Authorization: Bearer ok:demo-uid:demo@example.com" http://localhost:8080/api/me/earnings

# mobile (talks to the Railway backend unless API_BASE_URL is set)
cd mobile && flutter test && flutter run
cd mobile && flutter run --dart-define=API_BASE_URL=http://10.0.2.2:8080   # Android emulator → local backend
```

## Configuration
Copy `.env.example` to `.env` and fill in the values. `docker compose up -d` starts a local MySQL from it. The backend reads from the environment:

| Variable | What |
| --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | MySQL |
| `PORT` | HTTP port (default 8080) |
| `FIREBASE_PROJECT_ID` | Firebase project id. Required outside tests: without it there is no token verifier and the app refuses to start |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | the whole service-account key JSON (Firebase console → Project settings → Service accounts → Generate new private key). Secret: environment variable only, never committed or logged |
| `ADMIN_FIREBASE_UIDS` | comma-separated Firebase UIDs that are ADMIN; everyone else is CREATOR. Re-read on every request (change it and redeploy to promote or demote) |

## Firebase setup
1. Create a Firebase project; in Authentication → Sign-in method enable **Email/Password**.
2. Create the accounts in Authentication → Users (one admin, creators). Put the admin's UID in `ADMIN_FIREBASE_UIDS`.
   **Then turn off self-registration:** Authentication → Settings → User actions → untick "Enable create (sign-up)". Leaving the app without a sign-up screen does not stop sign-ups: with Email/Password enabled, anyone holding the public API key from `google-services.json` can create an account through Firebase's REST API, and the backend would accept that account's tokens as a CREATOR. With sign-up off, only accounts you create can sign in.
3. Generate a service-account key and paste its JSON into the backend's `FIREBASE_SERVICE_ACCOUNT_JSON` variable; set `FIREBASE_PROJECT_ID`.
4. In `mobile/`: `flutterfire configure --platforms=android` writes `lib/firebase_options.dart` and `android/app/google-services.json`. These hold client identifiers, not secrets; restrict the Android API key to the app's package in the Google Cloud console.

## Deploy (Railway)
One Railway project with two services: **MySQL** (Railway template) and **backend** (this GitHub repo).

Backend service settings:
- Root Directory: `backend`
- Config file path: `/backend/railway.json` (Railway does not look for the config file inside the root directory by itself; without this the healthcheck and restart policy are ignored)
- Deploys on every push to `main`. Railway's UI did not offer a "Wait for CI" option, so CI (GitHub Actions) and the deploy run in parallel; a broken commit can still deploy.
- Networking: generate a public domain

Backend service variables (reference the MySQL service; Railway's own `MYSQL_URL` is `mysql://…`, not JDBC):
```
DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}
DB_USERNAME=${{MySQL.MYSQLUSER}}
DB_PASSWORD=${{MySQL.MYSQLPASSWORD}}
FIREBASE_PROJECT_ID=<project id>
FIREBASE_SERVICE_ACCOUNT_JSON=<service-account key JSON>
ADMIN_FIREBASE_UIDS=<admin uid>[,<admin uid>]
```
Railway sets `PORT` itself. Check: `curl -i https://<domain>/actuator/health` → `200 {"groups":["liveness","readiness"],"status":"UP"}`; `curl -i https://<domain>/api/me` → `401` `UNAUTHENTICATED`.

## Known limitations
- No payouts yet. Earnings can be recorded and read through the API but not edited or deleted, lists are not paginated, and the app does not show them until slice 2b.
- No in-app sign-up or password reset; accounts are made in the Firebase console.
- Android only for now (`flutterfire configure` is run for Android).
- PayPal is sandbox only.
