# Security: PayDay

<!-- Any change to a privacy claim here must be made in README, demo script, UI text and code comments in the same change. -->

## Assets to protect
- Payout actions (sandbox money movement) and their idempotency
- Identity: Firebase ID tokens, user roles
- Personal data: creators' PayPal emails, FCM tokens
- Secrets: PayPal client id/secret, PayPal webhook id, Firebase service account, DB password

## Roles and permissions
| Role | Can read | Can change | Cannot |
| --- | --- | --- | --- |
| Anonymous | `/actuator/health` | — | any `/api` data |
| Creator (own data) | own profile, own earnings, own payout items | own PayPal email, own FCM token | other creators' data; admin endpoints. Anyone who can sign in to the Firebase project is a creator, so sign-up must stay off (see Threats) |
| Admin | all earnings, batches, items (PayPal emails masked in lists) | earnings, payout batches | change a submitted batch; resend an UNKNOWN batch automatically |
| PayPal webhook | — | batch / item status (signature-verified) | anything else |

## Threats
| Threat | Where | Defence | Test |
| --- | --- | --- | --- |
| IDOR on another creator's earnings | `/me/earnings` | creator id from verified token only | slice 2 |
| Forged / expired / revoked Firebase token, disabled account | all requests with `Authorization` | Admin SDK `verifyIdToken(token, checkRevoked=true)`; 401 with `TOKEN_INVALID` / `TOKEN_EXPIRED` / `TOKEN_REVOKED` / `USER_DISABLED`; token never logged or echoed | `FirebaseForgedTokenTest` (real SDK, self-signed RS256), `FirebaseIdTokenVerifierTest`, `AuthApiTest` |
| Firebase unreachable treated as "anonymous" | auth filter | key-fetch / revocation-lookup / unknown SDK failure → 503 `AUTH_UNAVAILABLE`, request refused | `FirebaseIdTokenVerifierTest`, `AuthApiTest.verifierDownIs503NotAnonymous` |
| Malformed or duplicated `Authorization` header | auth filter | exactly one `Bearer <token>` (case-sensitive scheme, no spaces, ≤ 4096 chars), else 401 before verification | `AuthApiTest.malformedAuthorizationHeadersAreRejectedBeforeVerification`, `twoAuthorizationHeadersAreRejected` |
| Role escalation via client-supplied id / role | `/api/me`, `/api/admin/**` | identity only from the verified token; role recomputed from `ADMIN_FIREBASE_UIDS` on every request; query, body and `X-*` headers ignored | `AuthApiTest.clientSuppliedIdentityIsIgnored`, `UserServiceTest.roleFollowsTheAllowlistOnEveryCall` |
| Path-variant bypass of `/api/admin/**` | security rules | Spring Security path matching + strict firewall; anything outside `/api/**` and `/actuator/**` is denied | `AuthApiTest.pathVariantsNeverReachAdminEndpointForCreator` (case, trailing slash, `./`, `../`, `//`, `%2F`, `;`, suffix) |
| Open self-registration: a stranger creates a Firebase account with the public API key and gets a CREATOR row; the token's `email` is not checked for `email_verified`, so they could register as a real creator's address | Firebase Auth settings, `UserService` | **Operational defence:** Firebase console → Authentication → Settings → User actions → "Enable create (sign-up)" off (README "Firebase setup", step 2). Not testable in code; check the setting after creating the project. **Code rule for slice 2+:** never match an account to earnings or payouts by email; always by the user id of a row an admin linked on purpose. Admin lists show masked emails only | manual check of the console setting; slice 2 tests |
| Database down while a valid token arrives | auth filter | filter catches the failure and answers 503 `SERVICE_UNAVAILABLE` in the standard error shape; logs the exception class only | `DatabaseDownTest` |
| Generated default password in logs | Spring Security auto-configuration | a `UserDetailsService` bean that has no users stops Boot creating and logging one | `StartupLogTest` |
| Duplicate user rows on concurrent first sign-in | `UserService` | `users.firebase_uid` unique; losing insert re-reads | `UserServiceTest.concurrentFirstLoginCreatesOneRowAndBothCallersGetIt` |
| Email exposure in admin lists | `/api/admin/users` | emails masked (`a***@example.com`) | `AuthApiTest.adminListsUsersWithMaskedEmails` |
| Double payout (double click, retry, two admins) | batch submit | unique `sender_batch_id`, optimistic lock, state check under lock | slice 3 (concurrent submit test) |
| Lost reply / timeout after PayPal accepted | batch submit | mark `UNKNOWN`, one lookup by id, then manual review | slice 3 |
| Forged webhook | webhook endpoint | PayPal signature verification | slice 4 |
| Replayed / reordered webhook | webhook endpoint | `event_id` unique; status only moves forward | slice 4 |
| Secret leak in logs | PayPal / Firebase errors | sanitise errors (name + first line), mask emails | slice 3 |
| Actuator info leak | `/actuator/*` | only `health` exposed, `show-details=never` | slice 0 (`HealthEndpointTest`) |

## Privacy claims, per party
| Party | Already knows | Can infer from public data | Our claim |
| --- | --- | --- | --- |
| Our server | creator PayPal emails, earnings, FCM tokens | — | Stores only what payouts need; never logs full emails |
| PayPal | receiver emails and amounts (it moves the money) | — | We send only email, amount, currency, note |
| Other creators | nothing | nothing | Cannot see other creators' data |

## External services
| Service / SDK | Version | Network | Timeout | Rate limit | On failure |
| --- | --- | --- | --- | --- | --- |
| PayPal Payouts REST | TODO (slice 3) | sandbox | TODO | TODO | 5xx/429 backoff; timeout → UNKNOWN |
| Firebase Admin SDK (auth; FCM in slice 5) | `firebase-admin` 9.12.0 (Storage/Firestore clients excluded) | Firebase project from `FIREBASE_PROJECT_ID`, key from `FIREBASE_SERVICE_ACCOUNT_JSON` | connect 5 s, read 5 s | Google public keys cached by the SDK; one revocation lookup per request | token problems → 401; key fetch / lookup / unknown errors → 503 `AUTH_UNAVAILABLE`; no retry (the client retries); without `FIREBASE_PROJECT_ID` the app refuses to start |
| Railway MySQL | 8.x | production | Hikari 10s connect | — | health DOWN → 503 |
