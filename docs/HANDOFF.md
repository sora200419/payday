# Handoff (written 2026-12-06, end of slice 1)

Read this first in a new session, then run the commands under "Next" to confirm the state before changing anything. Nothing below is a substitute for running them.

## 1. Done (with the commands that were run)
| What | Evidence |
| --- | --- |
| Slice 0 walking skeleton | `4efb8a8` on `main`; prod health 200 on 2026-12-05 |
| Slice 1 backend + mobile code | PR 1 merged by the user 2026-12-06 05:37 UTC (`119755e`); slice commit `1ed7fae` |
| Mobile Firebase config + `main.dart` | PR 2 merged 2026-12-06 08:38 UTC (`a6f9567`) |
| Backend tests | `cd backend && ./mvnw -B verify` → exit 0, 45 tests, 0 failures, 0 errors (run before the PR 1 commit; Docker Desktop must be running) |
| Mobile checks | `cd mobile && flutter analyze` → no issues; `flutter test` → 22 passed (re-run on the PR 2 branch) |
| CI | PR 1 run 47610715893 pass; `main` after PR 1 run 47613948628 pass; PR 2 run 47627588626 pass |
| Guard-removal proof | table in `PLAN.md` (each removed guard made its test fail; files restored from backups, hash-checked) |
| Referee review | `harness-review`: round 1 CHANGES_REQUIRED (R1 to R8), round 2 PASS. The reviewer reran both suites; it did not rerun the guard-removal runs |
| Production | curl on 2026-12-06 08:20 UTC: `/actuator/health` 200 `UP`; `/api/me` without token → 401 `UNAUTHENTICATED`; `Bearer garbage` → 401 `TOKEN_INVALID` |
| Firebase project | `payday-45542`; Email/Password on; "Enable create (sign-up)" off; accounts admin@, creator1@, creator2@gmail.com; Railway variables `FIREBASE_PROJECT_ID`, `FIREBASE_SERVICE_ACCOUNT_JSON`, `ADMIN_FIREBASE_UIDS` set by the user |

## 2. In progress
- Slice 2 plan is committed (`PLAN.md`, split into 2a backend / 2b Flutter) on branch `feat/slice-2a-earnings-api`. PR 3 (slice 1 handoff) is merged (`676cfa5`).
- **2a step 1 done** (migration V2, `Earning*`, `EarningService.create`, admin + `/api/me/earnings` controllers, `EarningApiTest` with 10 tests). `cd backend && ./mvnw -B verify` → exit 0, 55 tests (45 + 10), 0 failures, 0 errors. Left for later steps (validation and strict JSON were added in step 2): deadlock retry, 503 mapping, IDOR/path tests, guard-removal proofs. The tests were written before the code but the red run was only a compile failure; the guard-removal runs in step 5 are what prove they catch bugs.
- **2a step 2 done** (validation, strict inbound JSON, error codes). `cd backend && ./mvnw -B verify` → exit 0, 71 tests (55 + 16), 0 failures, 0 errors. `JsonStrictnessScopeTest` (a) was run first and failed on the assertion (server answered 201 for `amount: 12.5` and for an unknown `status` field); it passed after `StrictRequestJsonConfig` was added. Done: `VALIDATION_FAILED` with `field`, strict mapper on the MVC server converter only, explicit handlers for `HttpMessageNotReadableException`, `MethodArgumentNotValidException` and `MethodArgumentTypeMismatchException`, UTC period window, amount range, note normalisation, UTC-boundary unit test. Choices are in `docs/DECISIONS.md`.
- **Decided by the user (2026-12-06), recorded in `DECISIONS.md` items 6 and 7:**
  - Plan test (c) (Boot `RestClient.Builder` stays lenient) is NOT written in 2a and no dependency is added now. It is a **required test in slice 3**, the slice that first makes an outbound PayPal call (`BRIEF.md` only says "Slice 3–4: payouts + webhooks"; `CLAUDE.md` says WireMock for PayPal is added in slice 3). Slice 3 adds the RestClient dependency with the PayPal client, then writes (c) with `MockRestServiceServer` returning JSON with unknown fields. Slice 3's plan must list it as a to-do. Only (b) exists today.
  - `?creatorId=` with an empty value means "no filter" (200): accepted.
- Other plan deviation found in step 2: the plan said slice 1 already mapped `HttpMessageNotReadableException` to 400, but it fell to 500 (fixed, `DECISIONS.md` item 5).
- Step 1 choices the plan did not spell out: `ApiException(ErrorCode)` in `dev.payday.error` for business errors (409/422); admin view includes `createdBy` (the plan says only the creator view hides it); `creatorId` is a nullable `Long` in the request until step 2 adds validation.
- No other uncommitted work. `FlutterFire CLI 1.5.0` is installed globally (`%LOCALAPPDATA%\Pub\Cache\bin`, not on the bash PATH; call `flutterfire.bat`).

## 3. Next
1. Slice 2a, step 3 of `PLAN.md` ("2a 内部顺序"): concurrent creates (20 rounds), deadlock (`CannotAcquireLockException`) retry once then 503, database down on insert. Test (c) is settled (moved to slice 3), so nothing to ask first; start only when the user says go. Each step ends with `./mvnw -B verify` green, a commit, and an updated "In progress" here.
2. Design choices the plan does not settle: stop and ask the user, do not decide.
3. Not yet re-checked: `curl -i https://payday-production-5987b67e.up.railway.app/actuator/health` and `/api/me` (expect 200, then 401 `UNAUTHENTICATED`); the deploy of PR 2 was not separately verified.

## 4. Known problems and things not verified
- **Phone test not run.** The user decided to do it after payouts are built. Plan: USB debugging, `cd mobile && flutter run`, sign in as creator1@ (expect Creator) and admin@ (expect Admin), wrong password, sign-out.
- **No valid-token request has been made against production.** Only no-token and garbage-token requests were tried, so the Firebase service-account path in production is untested.
- **Admin API 403/200 is covered only by `AuthApiTest`.** The app has no admin screen (user decision, 2026-12-06; admin UI later, probably web).
- **502 at about 08:18 UTC** during the PR 1 redeploy; the cause was never read from the Railway logs (the Railway dashboard showed "Crashed" earlier). Do not assume a cause.
- **The PR 2 redeploy was not checked after it finished.** A curl 13 seconds after the merge hit the older deployment.
- **The Firebase API key in `google-services.json` is committed** (client identifier, by design) but has not been restricted to the app package in the Google Cloud console, as the README advises.
- **The service-account key file is still in the user's Downloads folder**, and part of the file (`private_key_id`) appeared in a screenshot. Delete the file; rotate the key if in doubt.
- Railway deploys in parallel with CI and does not wait for it.
- Mobile Firebase is configured for Android only.
- `harness-postmortem` has not been run. Candidates: Docker Desktop stopped mid-run; Firebase SDK final classes defeat Mockito (fixed by the `SdkCheck` seam).

## 5. Key decisions and why
- **Firebase Auth, backend verifies the ID token only.** No passwords or sessions in our database; accounts are made in the Firebase console.
- **`verifyIdToken(token, checkRevoked=true)`.** Disabled or revoked accounts are rejected even while their one-hour token is still valid. Firebase unreachable → 503 `AUTH_UNAVAILABLE`, never "anonymous".
- **ADMIN comes from the `ADMIN_FIREBASE_UIDS` allowlist and is re-checked on every request; everyone else is CREATOR.** No role is trusted from the database or the client, so nobody can promote themselves; demote by removing the uid and redeploying. Admin lists only show masked emails.
- **Self-registration is off in Firebase.** The API key is public, so anyone could otherwise create an account and get a CREATOR row. Never match accounts to earnings or payouts by email; use the id of a row an admin linked on purpose (`docs/SECURITY.md`).
- **One error shape** `{ "error": { "code", "message" } }`, codes in one enum; Spring's own 4xx errors are mapped into it.
- **Tests use a fake verifier** (`ok:<uid>[:<email>]`) and a fixed clock; the real SDK is used only in `FirebaseForgedTokenTest`.
- **FlutterFire pins:** `firebase_core` 5.1.0, `firebase_auth` 7.0.1, `http` 1.6.0 (5.2.0 needs Flutter 3.44; 7.1.0 needs Dart 3.12). Android `minSdk` 24.
- **No admin page yet** (KISS for the MVP; admin work is payout review, better on a computer).
