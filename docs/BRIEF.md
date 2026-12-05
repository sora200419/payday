# Brief: PayDay

## Goal
A creator revenue-share app: a platform admin pays out creators' earnings in one batch through PayPal Payouts (sandbox); creators see their earnings in a Flutter app and get a push notification when they are paid. Built as a portfolio piece showing Java/Spring Boot, MySQL, PayPal Payouts, Flutter and Firebase.

## Who uses or judges it
- Judges: job interviewers reviewing the repo, README and demo video.
- In-app users: one admin, several creators (sandbox accounts).

## Deadline
2026-12-27 (MVP, started 2026-12-06).

## Core user path
1. Creator / admin signs in with Firebase Auth.
2. Admin records earnings for creators.
3. Creator sees their own earnings list.
4. Admin creates a payout batch from unpaid earnings and submits it to PayPal Payouts sandbox.
5. PayPal webhook updates batch / item status.
6. Creator gets an FCM push and sees the earning marked PAID.

## Acceptance criteria
- [ ] End-to-end sandbox payout works: batch submitted → webhook received → push delivered.
- [ ] A batch can never be paid twice (idempotent `sender_batch_id`, optimistic locking); timeouts become `UNKNOWN`, never auto-resent.
- [ ] Creators only ever see their own data; admin endpoints require ADMIN.
- [ ] `./mvnw verify` and `flutter test` green in CI; Railway `/actuator/health` returns 200.

## Out of scope (not doing)
- Real (live) PayPal money; KYC; tax forms; multi-currency conversion.
- AWS SNS, Firestore inbox, scheduled reconciliation (stretch only).
- iOS release builds / app store publishing.

## Milestones
| Date | Milestone | Done when |
| --- | --- | --- |
| 2026-12-07 | Walking skeleton deployed (slice 0) | Repo on GitHub, CI green, Railway health 200 |
| ~2026-12-10 | Slice 1–2: login + earnings | Creator sees own earnings in app |
| ~2026-12-17 | Slice 3–4: payouts + webhooks | Sandbox batch reaches SUCCESS via webhook |
| ~2026-12-20 | Slice 5: FCM push; feature freeze | Push received on device/emulator |
| 2026-12-27 | Delivery (slice 6) | Everything in Deliverables submitted |

## Deliverables
- [ ] GitHub repository with README and architecture diagram
- [ ] Deployed backend URL (Railway)
- [ ] Demo video (admin pays out → creator gets push)
- [ ] Resume bullet points backed by working code

## Open questions
- TODO: Android emulator only, or also a physical device for the FCM demo?

## Demo / delivery script
1. TODO (written in slice 6, run for real before delivery)
