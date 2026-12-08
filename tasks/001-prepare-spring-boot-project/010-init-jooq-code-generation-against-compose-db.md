---
id: 10
title: Init jOOQ code generation against compose DB
status: done
tags: [prepare]
created: 2026-12-08
---

# Scope
Generate jOOQ classes from the compose Postgres schema and commit them. Depends on #9.

# Decision
Code is generated against the running compose DB and committed, so a regular `./gradlew build`
needs neither a running DB nor Docker for codegen. Trade-off: regeneration after a migration change is manual.

# Versions
- `spring-boot-starter-jooq`: version from the Spring Boot BOM
- Official jOOQ Gradle plugin `org.jooq.jooq-codegen-gradle`, version equal to the jOOQ version
  managed by Spring Boot 4.2.0 (check with `./gradlew dependencyInsight --dependency org.jooq:jooq`)

# Requirements
- Codegen connects to the compose DB on `127.0.0.1`; URL, user, password come from environment variables
  (same keys as `.env`), never hard-coded in the build file.
- Input schema `public`; exclude `flyway_schema_history`.
- Output directory `src/generated/java`, package `com.dem.indexer.db`, added to the main source set.
- Codegen is not part of `./gradlew build`; it runs only via `./gradlew jooqCodegen`.
- Spotless excludes `src/generated`.
- Regeneration workflow is documented in `README.md`:
  `docker compose up -d db` → app applies migrations → `./gradlew jooqCodegen` → commit generated code.

# Acceptance criteria
- Generated classes for table `placeholder` are committed.
- `./gradlew build` passes with Docker Compose stopped (Testcontainers still needs Docker for tests).
- An integration test (Testcontainers) inserts and reads a `placeholder` row via `DSLContext`.
