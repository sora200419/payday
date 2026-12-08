# PayDay

## Mode
MVP / personal portfolio work (interview showcase). Touches **money, identity, personal data** — those paths are never MVP-relaxed.
Workflow: follow `~/.claude/skills/new-project/SOP.md` for this mode. Goal, scope and milestones: `docs/BRIEF.md`. Entities and invariants: `docs/DATA_MODEL.md`. UI direction and screens: `docs/DESIGN.md`. Permissions, threats and privacy claims: `docs/SECURITY.md`. Current slice: `PLAN.md`.

- MVP: keep it simple (KISS). Write the most direct code that works; no abstraction layers, caches or queues for future scale unless BRIEF asks for them.
- Money (payouts, webhooks), identity (Firebase token checks, roles) and personal data (PayPal email): Plan first, tests for concurrency / replay / timeout / reordering, then `harness-review`.

## Stack
- Backend: Spring Boot 4.2.0 (Maven wrapper 3.3.4 → Maven 3.10.2), Java 21 (`java.version=21` → `--release 21`; local JDK is 22, CI and Docker use Temurin 21)
- Database: MySQL 8.4; schema only via Flyway migrations (`backend/src/main/resources/db/migration`); Hibernate `ddl-auto=validate`
- Tests: JUnit 5 + Spring Boot Test + Testcontainers MySQL (`mysql:8.4`); WireMock for PayPal (added in slice 3)
- Mobile: Flutter 3.29.1 stable / Dart 3.7.0 (`mobile/`); Firebase Auth (slice 1) + FCM (slice 5)
- Auth: backend `com.google.firebase:firebase-admin` 9.12.0 (Storage/Firestore clients excluded), `verifyIdToken(token, true)` behind `IdTokenVerifier`; mobile `firebase_core` 5.1.0, `firebase_auth` 7.0.1, `http` 1.6.0, pinned exactly because firebase_core 5.2.0 needs Flutter 3.44 and firebase_auth 7.1.0 needs Dart 3.12. Android minSdk 24 (FlutterFire requirement).
- Payments: PayPal Payouts API, sandbox only
- Hosting: Railway (service root `backend/`, Dockerfile build, Railway MySQL); GitHub Actions CI

## Common Commands
Run from the repo root unless noted. `./mvnw verify` needs Docker running (Testcontainers).
- Backend build + all tests: `cd backend && ./mvnw verify`
- Backend dev server with a throwaway MySQL container: `cd backend && ./mvnw spring-boot:test-run`
- Backend against local compose MySQL: `docker compose up -d`, set `DB_URL` / `DB_USERNAME` / `DB_PASSWORD`, then `cd backend && ./mvnw spring-boot:run`
- Mobile analyze / test: `cd mobile && flutter analyze && flutter test`
- Mobile run: `cd mobile && flutter run`
- Migrate: Flyway runs automatically on backend startup (also on Railway deploy)

## Environments
| | Local | Production (portfolio demo) |
| --- | --- | --- |
| Backend URL | http://localhost:8080 | https://payday-production-5987b67e.up.railway.app |
| Health | `/actuator/health` | `/actuator/health` |
| Database | compose MySQL or Testcontainers | Railway MySQL |
| PayPal | sandbox | sandbox (never live) |
| Secrets from | process env (`.env` for compose) | Railway service variables |
| Firebase | `spring-boot:test-run` and tests use a fake verifier (no project); `spring-boot:run` needs `FIREBASE_PROJECT_ID` + `FIREBASE_SERVICE_ACCOUNT_JSON` | `FIREBASE_PROJECT_ID`, `FIREBASE_SERVICE_ACCOUNT_JSON`, `ADMIN_FIREBASE_UIDS` (Railway variables) |
| Deploys when | — | push to `main` (Railway GitHub integration), in parallel with CI; Railway does not wait for CI (see README "Deploy") |

- CI: `.github/workflows/ci.yml` — backend `./mvnw -B verify`; mobile `flutter analyze` + `flutter test`.
- Live state comes from Railway's deploy records and logs, never inferred from config.

## Conventions
- API errors: one shape, `{ "error": { "code": "SNAKE_CASE", "message": "..." } }`; codes listed in one Java enum.
- Money: `BigDecimal` / `DECIMAL(19,2)` with currency next to it; never `float`/`double`. Amounts travel as JSON strings.
- Request bodies are strict (unknown or duplicate fields, numbers for strings, floats for longs → 400), only on the MVC server converter (`StrictRequestJsonConfig`). Calls to external APIs use Boot's default lenient mapper; never register the strict mapper as a global bean.
- Times stored in UTC (`TIMESTAMP(6)` / `Instant`).
- Current user comes from the verified Firebase ID token only, never the request body.
- Tests use a fixed `Clock`, never the real date.
- Logs never contain secrets, tokens, auth headers or full PayPal emails; sanitise PayPal/Firebase errors before logging or returning.
- Every external call has a timeout; retry with backoff only on 5xx / 429.

## Git
- Branches: `feat/…`, `fix/…`, `chore/…`. Conventional Commits; one slice per commit.
- Never commit `.env*` (except `.env.example`), service-account JSON, keys or build output.

## Project Structure
- `backend/` — Spring Boot app (`dev.payday`), Dockerfile, `railway.json`
- `mobile/` — Flutter app
- `docker-compose.yml` — local MySQL only
- `docs/` — BRIEF, DATA_MODEL, DESIGN, SECURITY

## Red Lines
- A `sender_batch_id` is submitted to PayPal at most once; a batch whose outcome is unknown is marked `UNKNOWN` and never auto-resent.
- An earning belongs to at most one non-failed payout item at a time.
- Secrets only in environment variables; `.env.example` keeps placeholders.
- Schema changes only through new Flyway migrations; never edit an applied migration.

# Mishaps and Prevention Rules
<!-- Project-specific lessons from harness-postmortem. One rule, at most 2 sentences, with date and source. -->
