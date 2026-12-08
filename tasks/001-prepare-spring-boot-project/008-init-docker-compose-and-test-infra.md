---
id: 8
title: Init Docker Compose with Postgres and test infrastructure
status: done
tags: [prepare]
created: 2026-12-08
---

# Scope
Run the application and Postgres as separate containers via Docker Compose, and set up integration tests.
Depends on #7.

# Versions
- Postgres image `postgres:18` (multi-arch, arm64 for Apple Silicon)
- Application base image `eclipse-temurin:25-jre` (multi-arch)
- Testcontainers, JUnit 5, Postgres JDBC driver: versions from the Spring Boot BOM

# Requirements
## Application image
- The jar is built on the host (`./gradlew bootJar`) and copied into the image; no Gradle build inside Docker.
- The process runs as a non-root user.

## Compose
- Services: `db` (Postgres) and `app`.
- Postgres data lives on a named volume, not a bind mount (bind mounts are slow on macOS).
- `db` has a `pg_isready` healthcheck; `app` uses `depends_on` with `condition: service_healthy`.
- `app` has a healthcheck against `/actuator/health/readiness`; make sure the image has a tool to call it.
- Configuration via environment variables: DB host, port, name, user, password, `INDEXER_ROLE`.
- Secrets: `.env` holds local values and is added to `.gitignore`; commit `.env.example` with keys only, no values.
- Ports: publish the app port; publish the DB port only on `127.0.0.1` (needed for jOOQ codegen in #10).
- Only official multi-arch images, so they run natively on arm64.

## Test infrastructure
- JUnit 5 with Spring Boot Testcontainers support (`@ServiceConnection`) on `postgres:18`.
- One integration test: the context starts against a Testcontainers DB and executes `select 1`.
- Tests must not depend on the compose DB.

# Acceptance criteria
- `./gradlew bootJar && docker compose up` brings both containers to `healthy`.
- Data survives `docker compose down` / `up` (without `-v`).
- The DB is not reachable from outside localhost.
- `git status` never shows `.env`; `.env.example` is committed.
- `./gradlew build` runs the integration test with Testcontainers and passes.
