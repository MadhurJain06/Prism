# Prism

Prism is a Promotion and Pricing Engine (P3) starter project with one Spring Boot backend and a React dashboard.

## Prerequisites

- Java 21
- Maven 3.9+
- Node.js 20.19+ or 22.12+
- Docker Compose (for local PostgreSQL)

## Local setup

1. Copy `.env.example` to `.env` and adjust the local values if needed. `.env` is ignored by Git.
2. Start PostgreSQL: `docker compose up -d postgres`
3. Run the backend in a terminal:

   ```powershell
   cd backend
   mvn spring-boot:run
   ```

   The API health endpoint is `http://localhost:8080/api/health`; Actuator health is at `http://localhost:8080/actuator/health`.

4. In another terminal, install and start the frontend:

   ```powershell
   cd frontend
   npm install
   npm run dev
   ```

   Open the local URL printed by Vite (normally `http://localhost:5173`).

The backend reads its database connection from `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`. The defaults target the local Compose database. Compose reads `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` and `POSTGRES_PORT` from the environment or `.env`; its local defaults are for development only. Spring Boot reads the process environment, so set the `SPRING_DATASOURCE_*` variables in the backend terminal if you change those values in `.env`.

## Build

```powershell
cd backend; mvn package
cd ..\frontend; npm ci; npm run build
```

Tailwind CSS 4 is integrated through its Vite plugin. shadcn/ui is not included in this starter; it can be added when reusable component needs are defined.
