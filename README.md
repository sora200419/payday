# PayDay

A creator revenue-share app. A platform admin pays out creators' earnings in one batch through the PayPal Payouts API (sandbox); creators see their earnings in a Flutter app and get a Firebase Cloud Messaging push when they are paid.

Monorepo: `backend/` (Java 21, Spring Boot 4, MySQL 8, Flyway) and `mobile/` (Flutter, Firebase).

## What works now
- Backend skeleton with `GET /actuator/health` (only health exposed, no details), tested against a real MySQL 8.4 container.
- Flutter app skeleton (default template).
- CI: backend `./mvnw verify`, mobile `flutter analyze` + `flutter test`.

## Run it
Requirements: JDK 21+, Docker, Flutter 3.29.

```bash
# backend tests (starts a MySQL container via Testcontainers)
cd backend && ./mvnw verify

# backend dev server with a throwaway MySQL container
cd backend && ./mvnw spring-boot:test-run
curl http://localhost:8080/actuator/health

# mobile
cd mobile && flutter test && flutter run
```

## Configuration
Copy `.env.example` to `.env` and fill in the values. `docker compose up -d` starts a local MySQL from it; the backend reads `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` and `PORT` from the environment.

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
```
Railway sets `PORT` itself. Check: `curl -i https://<domain>/actuator/health` → `200 {"status":"UP"}`.

## Known limitations
- Skeleton only: no login, earnings or payouts yet.
- PayPal is sandbox only.
