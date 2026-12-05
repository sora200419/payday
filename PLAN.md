# Plan: current slice

## Slice
Slice 0 — walking skeleton: empty backend + empty Flutter app, CI, deployed to Railway.

## Phase 1: backend and infra
- [x] Spring Initializr project, Boot 4.2.0, Java 21 (`backend/pom.xml`)
- [x] Env-driven config, actuator health only (`backend/src/main/resources/application.properties`)
- [x] Health integration test on Testcontainers MySQL 8.4 (`backend/src/test/java/dev/payday/HealthEndpointTest.java`)
- [x] Local MySQL (`docker-compose.yml`, `.env.example`)
- [x] Dockerfile + Railway config (`backend/Dockerfile`, `backend/railway.json`)
- [x] CI (`.github/workflows/ci.yml`)

## Phase 2: mobile and delivery
- [x] `flutter create` (`mobile/`)
- [x] GitHub repo created and pushed (https://github.com/sora200419/payday, public); CI green (run 47552487177)
- [x] Railway service (root `backend/`) + MySQL; `/actuator/health` → 200 (`curl` on 2026-12-05 18:31 UTC: `HTTP/1.1 200` `{"groups":["liveness","readiness"],"status":"UP"}`; `/actuator/env` → 404)

## Verification gate
- [x] `cd backend && ./mvnw verify` (Docker running)
- [x] `harness-review` round 1: PASS (R1–R3 deploy docs fixed in README/CLAUDE.md; R5 DATA_MODEL fixed)
- [x] `cd mobile && flutter analyze && flutter test`
- [x] CI green on main
- [x] `curl -i https://payday-production-5987b67e.up.railway.app/actuator/health` → 200
