# Prism

Prism is a Promotion and Pricing Engine with one Spring Boot backend, a React/Vite frontend, and PostgreSQL.

## Prerequisites

- Docker Desktop (or Docker Engine) with Docker Compose v2 running.
- Java 21 and Maven 3.9+ to run or test the backend outside Docker.
- Node.js 22+ and npm to run or build the frontend outside Docker.

## Run the complete stack

From the project root, create a local environment file if one does not already exist, then run the exact Compose command:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose up --build
```

The example values are for local development only. `.env` is ignored by Git. Change its port settings if a host port is occupied. Compose persists PostgreSQL data in `prism_prism-postgres-data`; `docker compose down` preserves that volume. Do not run `docker compose down -v` if you need the data.

| Service | Default address |
|---|---|
| Frontend | `http://localhost:5173` |
| Backend API | `http://localhost:8080` |
| Backend health | `http://localhost:8080/api/health` |
| PostgreSQL | `localhost:5432` |

The frontend is served as a production Vite build through Nginx. It forwards `/api/*` to the backend over the Compose network; the backend connects to PostgreSQL using the `postgres` service hostname. Flyway runs migrations at backend startup. To change host ports, set `FRONTEND_PORT`, `BACKEND_PORT`, or `POSTGRES_PORT` in `.env`. If you change `FRONTEND_PORT`, also set `PRISM_CORS_ALLOWED_ORIGIN` to match (for example `FRONTEND_PORT=3000` needs `PRISM_CORS_ALLOWED_ORIGIN=http://localhost:3000`); otherwise the backend rejects quote requests from the UI with HTTP 403. The API is also available through the frontend origin at `http://localhost:5173/api`.

Useful stack commands:

```powershell
docker compose ps
docker compose logs -f backend frontend postgres
docker compose stop       # stop without removing containers or data
docker compose start      # start stopped containers
docker compose restart    # restart running services
docker compose down       # remove containers/network; retain PostgreSQL volume
docker compose up -d      # start again in the background
```

## Demo data

A fresh database has no published rule set, so every quote returns 503. `scripts/demo-seed.sql` publishes a small demo rule set (apparel percentage discounts, a fixed mug discount, a 5% order-level threshold, plus an expired and an Nth-visit promotion that show up as ineligible). It is not a Flyway migration and is never applied automatically.

With the stack running (so Flyway has migrated the schema) and no rule set published yet, load it from the project root. In PowerShell:

```powershell
Get-Content scripts/demo-seed.sql | docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U prism -d prism
```

In bash:

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U prism -d prism < scripts/demo-seed.sql
```

Use your `POSTGRES_USER` / `POSTGRES_DB` values if you changed them in `.env`. The script runs in one transaction and refuses to run if a rule set is already active. Then open the simulator, click **Load sample cart** and **Calculate quote** to see discounts. Published rule sets are immutable, so to start over, stop the stack and run `docker compose down -v`. This deletes all PostgreSQL data, including quotes.

## Local development

Start PostgreSQL with `docker compose up -d postgres`. Run the backend from `backend` with `mvn spring-boot:run`; its default datasource is `jdbc:postgresql://localhost:5432/prism` with local-only `prism` credentials. For non-default settings, export `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` in the backend process environment. Run the frontend from `frontend` with `npm ci` and `npm run dev`. Vite proxies `/api` to `http://localhost:8080` during development.

## Tests and builds

Run Maven tests and package the backend:

```powershell
cd backend
mvn test -B
mvn package -B
```

The integration tests use Testcontainers and require Docker to be available. Build the frontend:

```powershell
cd frontend
npm ci
npm run build
```

## Implemented API

- `GET /api/health`
- `POST /api/quotes`
- `GET /api/quotes/{id}`

The quote endpoint evaluates the active published rule-set snapshot, stores the input/result/explanations and returns a pinned rule-set/evaluator version. Quote creation does not record a redemption.

## Known limitations

- There is no rule-publishing REST endpoint or administration UI. Publishing is currently available through the Java `RulePublishingService` used by tests and internal callers.
- Quotes are stored and retrieved as snapshots; there is no historical re-evaluation/replay endpoint or evaluator-version registry. Quote expiry is recorded, but checkout validation is not implemented.
- Checkout, completed-sale recording, redemption writes, customer guard-row locking, sale allocation persistence, and return persistence/workflows are not implemented. The schema and selected domain helpers do not make these end-to-end features available.
- Nth-visit eligibility counts `customer_visit` rows in the current UTC calendar month and treats the quote as the next visit (`completed count + 1`). Visit rows are not written by this application. Once-per-30-days eligibility reads redemption history, but quote creation does not reserve or consume a limit.
- Percentage discounts round down to integer minor units. Compatibility and composition are explicit; unresolved multi-promotion pairs are rejected. The quote service returns an error if exact optimization cannot complete or priority direction is needed but not configured.
- The requested p95 target (under 50 ms for 30 lines, 500 rules and 200 requests/second) has not been benchmarked.
- Authentication, external catalog/customer systems, payment/refund execution, Redis, Kafka, Kubernetes, and microservices are excluded.
