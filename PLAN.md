# Plan: current slice

## Slice
Slice 1 — sign-in: Firebase Auth (email + password) → backend verifies the ID token (Admin SDK, `checkRevoked=true`) → `GET /api/me`; `GET /api/admin/users` for ADMIN only (allowlist `ADMIN_FIREBASE_UIDS`, re-checked every request). Identity path: tests for forged / expired / revoked tokens, privilege escalation, client-supplied ids and path variants, plus `harness-review`.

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
- [ ] User: `firebase login --reauth`, create project, enable Email/Password, **turn off "Enable create (sign-up)"**, 1 admin + 2 creators, Railway variables (set them before merging to `main`: the backend refuses to start without `FIREBASE_PROJECT_ID`)
- [ ] `flutterfire configure --platforms=android` → `mobile/lib/firebase_options.dart`, `mobile/android/app/google-services.json`
- [x] `mobile/pubspec.yaml`: firebase_core 5.1.0, firebase_auth 7.0.1, http 1.6.0 (pinned exactly; core 5.2.0 needs Flutter 3.44, auth 7.1.0 needs Dart 3.12); Android `minSdk = 24`
- [x] `mobile/lib/auth/auth_service.dart`, `mobile/lib/api/api_client.dart`
- [x] `mobile/lib/screens/sign_in_screen.dart`, `mobile/lib/screens/home_screen.dart`, `mobile/lib/app.dart`
- [ ] `mobile/lib/main.dart`: initialise Firebase and run `PaydayApp` (waits for `firebase_options.dart`)
- [x] `mobile/test/` widget and client tests with fakes (22); guard-removal: breaking the `SessionEnded` mapping fails 2 widget/client tests
- [x] Docs: `docs/SECURITY.md`, `docs/DATA_MODEL.md`, `docs/DESIGN.md`, `README.md`, `CLAUDE.md`

## Verification gate
- [x] `cd backend && ./mvnw -B verify` → exit 0, 45 tests, 0 failures, 0 errors; log has 0 "generated security password" lines
- [x] `cd mobile && flutter analyze && flutter test` → exit 0, no issues, 22 passed
- [ ] `harness-review`: round 1 CHANGES_REQUIRED (R1 to R5 fixed above, R6 and R7 fixed, R8 not adopted: an expired real-SDK token adds little over the mapped codes already tested); re-review pending
- [ ] One commit on `feat/slice-1-auth`, pushed, CI green
- [ ] Merge to main (after asking the user); then prod `curl -i …/api/me` → 401 UNAUTHENTICATED, with `Bearer garbage` → 401 TOKEN_INVALID, health 200
- [ ] Emulator: creator → CREATOR + admin 403; admin → 200
