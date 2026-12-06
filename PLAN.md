# Plan: current slice

## Slice
Slice 1 — sign-in: Firebase Auth (email + password) → backend verifies the ID token (Admin SDK, `checkRevoked=true`) → `GET /api/me`; `GET /api/admin/users` for ADMIN only (allowlist `ADMIN_FIREBASE_UIDS`, re-checked every request). Identity path: tests for forged / expired / revoked tokens, privilege escalation, client-supplied ids and path variants, plus `harness-review`.

State, open problems and next steps for a new session: `docs/HANDOFF.md`.

Slice 0 (walking skeleton) is done: 4efb8a8 on main, CI green, prod health 200 (2026-12-05 18:34 UTC).

## Phase 1: data and backend
- [x] Dependencies: `com.google.firebase:firebase-admin:9.12.0` (Storage and Firestore excluded; checked with `dependency:tree`), `spring-boot-starter-security` + `-test` (`backend/pom.xml`)
- [x] Migration `backend/src/main/resources/db/migration/V1__create_users.sql`
- [x] `backend/src/main/java/dev/payday/user/{User,Role,UserRepository,UserService,MeController}.java`
- [x] `backend/src/main/java/dev/payday/auth/{IdTokenVerifier,VerifiedToken,AuthenticatedUser,TokenRejectedException,AuthUnavailableException,FirebaseIdTokenVerifier,FirebaseConfig,FirebaseAuthFilter}.java`
- [x] `backend/src/main/java/dev/payday/config/{SecurityConfig,ClockConfig}.java`
- [x] `backend/src/main/java/dev/payday/error/{ErrorCode,ApiError,ApiExceptionHandler}.java`
- [x] `backend/src/main/java/dev/payday/admin/AdminUserController.java`, `backend/src/main/java/dev/payday/util/EmailMasker.java`
- [x] `application.properties`, `.env.example`: `FIREBASE_PROJECT_ID`, `FIREBASE_SERVICE_ACCOUNT_JSON`, `ADMIN_FIREBASE_UIDS`
- [x] Tests: `AuthApiTest` (19), `UserServiceTest` (4), `FirebaseIdTokenVerifierTest` (12), `FirebaseForgedTokenTest` (2, real SDK, needs network to Google), `DatabaseDownTest` (1), `StartupLogTest` (2), `EmailMaskerTest` (2)
- [x] Guard-removal runs, each restored from a backup copy (not git) and hash-checked:

| Guard removed | Test that failed |
| --- | --- |
| ADMIN rule on `/api/admin/**` | `AuthApiTest`: `pathVariantsNeverReachAdminEndpointForCreator`, `clientSuppliedIdentityIsIgnored`, `creatorIsForbiddenFromAdminEndpoint` |
| `checkRevoked=true` (set to false) | `FirebaseIdTokenVerifierTest`: 11 of 12 |
| strict Bearer parsing | `AuthApiTest.malformedAuthorizationHeadersAreRejectedBeforeVerification` |
| unique-key retry on first login | `UserServiceTest.concurrentFirstLoginCreatesOneRowAndBothCallersGetIt` |
| role re-applied from allowlist on every request | `UserServiceTest.roleFollowsTheAllowlistOnEveryCall` |
| `UserDetailsService` bean (generated password) | `StartupLogTest`: both tests |
| database catch in `FirebaseAuthFilter` | `DatabaseDownTest.databaseFailureDuringSignInIsA503WithTheStandardBody` |
| 4xx branch in `ApiExceptionHandler` | `AuthApiTest.springClientErrorsKeepTheirStatusAndTheStandardBody` |

### Interfaces
```java
public interface IdTokenVerifier {
    /** @throws TokenRejectedException (401, code TOKEN_INVALID/EXPIRED/REVOKED/USER_DISABLED)
     *  @throws AuthUnavailableException (503 AUTH_UNAVAILABLE) */
    VerifiedToken verify(String idToken);
}
public record VerifiedToken(String uid, String email) {}
public User UserService.syncFromToken(String uid, String email);
```

### API contract
| Route | Auth | 200 | Errors |
| --- | --- | --- | --- |
| `GET /api/me` | signed in | `{ "id": 1, "email": "a@x.com", "role": "CREATOR" }` | 401 UNAUTHENTICATED / TOKEN_INVALID / TOKEN_EXPIRED / TOKEN_REVOKED / USER_DISABLED; 503 AUTH_UNAVAILABLE / SERVICE_UNAVAILABLE |
| `GET /api/admin/users` | ADMIN | `[{ "id", "email": "a***@x.com", "role", "createdAt" }]` | same + 403 FORBIDDEN |
| `GET /actuator/health` | none | unchanged | — |

Errors: `{ "error": { "code": "SNAKE_CASE", "message": "..." } }`.

## Phase 2: mobile and integration
- [x] User: Firebase project `payday-45542`, Email/Password enabled, "Enable create (sign-up)" off (confirmed by the user's console screenshot), 1 admin + 2 creators, Railway variables `FIREBASE_PROJECT_ID`, `FIREBASE_SERVICE_ACCOUNT_JSON`, `ADMIN_FIREBASE_UIDS` set. Evidence: the deployed backend starts and answers (see the verification gate); a valid-token request has not been made against production yet
- [x] `flutterfire configure --project=payday-45542 --platforms=android` → `mobile/lib/firebase_options.dart`, `mobile/android/app/google-services.json`, `mobile/firebase.json`, `google-services` Gradle plugin 4.4.4 (PR 2)
- [x] `mobile/pubspec.yaml`: firebase_core 5.1.0, firebase_auth 7.0.1, http 1.6.0 (pinned exactly; core 5.2.0 needs Flutter 3.44, auth 7.1.0 needs Dart 3.12); Android `minSdk = 24`
- [x] `mobile/lib/auth/auth_service.dart`, `mobile/lib/api/api_client.dart`
- [x] `mobile/lib/screens/sign_in_screen.dart`, `mobile/lib/screens/home_screen.dart`, `mobile/lib/app.dart`
- [x] `mobile/lib/main.dart`: initialise Firebase and run `PaydayApp` (PR 2; `flutter analyze` no issues, `flutter test` 22 passed)
- [x] `mobile/test/` widget and client tests with fakes (22); guard-removal: breaking the `SessionEnded` mapping fails 2 widget/client tests
- [x] Docs: `docs/SECURITY.md`, `docs/DATA_MODEL.md`, `docs/DESIGN.md`, `README.md`, `CLAUDE.md`

## Verification gate
- [x] `cd backend && ./mvnw -B verify` → exit 0, 45 tests, 0 failures, 0 errors; log has 0 "generated security password" lines
- [x] `cd mobile && flutter analyze && flutter test` → exit 0, no issues, 22 passed
- [x] `harness-review`: round 1 CHANGES_REQUIRED (R1 to R5 fixed above, R6 and R7 fixed, R8 not adopted: an expired real-SDK token adds little over the mapped codes already tested); round 2 PASS (the reviewer reran both test suites; it did not rerun the guard-removal runs)
- [x] Slice commit `1ed7fae` on `feat/slice-1-auth`, PR 1, CI green (run 47610715893: backend pass, mobile pass)
- [x] PR 1 merged by the user on 2026-12-06 05:37 UTC (`119755e`); `main` CI green (run 47613948628). PR 2 (mobile Firebase config) merged 08:38 UTC (`a6f9567`), CI green before the merge (run 47627588626)
- [x] Production, checked 2026-12-06 08:20 UTC with curl: `/actuator/health` 200 `UP`; `/api/me` no token → 401 `UNAUTHENTICATED`; `Bearer garbage` → 401 `TOKEN_INVALID`. A request at about 08:18 UTC returned 502 while the deploy was switching over; the cause was not read from the Railway logs
- [ ] Phone test (the user's decision: after payouts are built): creator → CREATOR, admin → ADMIN, wrong password shows an error, sign-out works. The admin API 403/200 is covered only by `AuthApiTest`; no admin screen exists, by decision
