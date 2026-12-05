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
| Creator (own data) | own profile, own earnings, own payout items | own PayPal email, own FCM token | other creators' data; admin endpoints |
| Admin | all earnings, batches, items (PayPal emails masked in lists) | earnings, payout batches | change a submitted batch; resend an UNKNOWN batch automatically |
| PayPal webhook | — | batch / item status (signature-verified) | anything else |

## Threats
| Threat | Where | Defence | Test |
| --- | --- | --- | --- |
| IDOR on another creator's earnings | `/me/earnings` | creator id from verified token only | slice 2 |
| Forged / expired Firebase token | all `/api` | Admin SDK verification, reject on failure | slice 1 |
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
| Firebase Admin SDK (auth, FCM) | TODO (slice 1) | Firebase project | TODO | — | auth: reject; FCM: log + continue |
| Railway MySQL | 8.x | production | Hikari 10s connect | — | health DOWN → 503 |
