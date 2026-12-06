# Data model: PayDay

<!-- Entities, relationships, ownership and invariants. Attributes are added per slice in Plan Mode;
     once a Flyway migration creates a table, the migration is the only source of truth for columns. -->

Schema files: `backend/src/main/resources/db/migration/V*__*.sql` (Flyway). `V1__create_users.sql` (slice 1) creates `users` (`firebase_uid` unique, `email`, `role`); PayPal email and FCM token come with their own migrations later.

Roles: `users.role` is not a source of truth. It is recomputed on every authenticated request from the `ADMIN_FIREBASE_UIDS` allowlist (ADMIN if listed, else CREATOR) and stored as a record of the last value; removing a UID from the list demotes it on its next request. A user row is created on the first authenticated request (concurrent first requests still produce one row).

## Entities
| Entity | What it is | Owned by |
| --- | --- | --- |
| users | A Firebase-authenticated person with role ADMIN or CREATOR; holds PayPal email and FCM token | the user (self) |
| earnings | An amount a creator earned for a period | the creator (`creator_id`); written by admin |
| payout_batches | One PayPal Payouts batch submission (`sender_batch_id`) | admin |
| payout_items | One creator's line in a batch, linked to the earnings it pays | batch; readable by that creator |
| webhook_events | A received PayPal webhook, for dedupe by `event_id` | system |

## Relationships
```mermaid
erDiagram
  USERS ||--o{ EARNINGS : earns
  PAYOUT_BATCHES ||--|{ PAYOUT_ITEMS : contains
  USERS ||--o{ PAYOUT_ITEMS : receives
  PAYOUT_ITEMS }o--|{ EARNINGS : pays
```
An earning has zero payout items while UNPAID, and may collect several over time (a FAILED item, then a retry), but at most one non-failed item at a time. The exact link (FK on earnings vs. link table) is decided in the slice 3 Plan.

## Invariants (rules that must never break)
- Money is never a float: `DECIMAL(19,2)` + currency column.
- An earning belongs to at most one non-failed payout item at a time.
- A `sender_batch_id` is unique and is submitted to PayPal at most once.
- A batch whose submission outcome is unknown goes to `UNKNOWN`: the system looks it up once by `sender_batch_id`; if that does not settle it, it waits for manual review. Never auto-resent.
- Status only moves forward (late or out-of-order webhooks never move it back).
- `webhook_events.event_id` is unique (each event processed once).

## Status transitions
- earnings: `UNPAID → IN_PAYOUT → PAID`; `IN_PAYOUT → UNPAID` only when its item finally FAILED.
- payout_batches: `DRAFT → SUBMITTING → SUBMITTED → SUCCESS | PARTIAL | FAILED`; `SUBMITTING → UNKNOWN` on timeout / unconfirmed result.

## Ownership and access
See the role table in `docs/SECURITY.md`.

## Conventions
- [x] Primary key: `BIGINT AUTO_INCREMENT`
- [x] Owner field on creator data: `creator_id`
- [x] `created_at` / `updated_at` on every table, UTC
- [x] Money: `DECIMAL(19,2)` + `currency CHAR(3)`
- [x] Status fields are enums (stored as `VARCHAR`), transitions listed above
- [x] Optimistic locking: `version` column on payout_batches (and items if needed)
- [ ] Delete: TODO (likely hard delete for drafts only; money rows are never deleted)
- [x] Unique: `users.firebase_uid`, `payout_batches.sender_batch_id`, `webhook_events.event_id`
