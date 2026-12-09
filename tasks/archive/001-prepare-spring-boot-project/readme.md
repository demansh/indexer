---
id: 1
title: Prepare spring boot project
status: doing
tags: [prepare]
created: 2026-12-08
---
# Goal
A runnable project skeleton: a Spring Boot monolith with roles, Postgres in Docker Compose, Flyway migrations,
committed jOOQ classes, formatting and integration test infrastructure.

# Definition of Done
- `docker compose up` starts the application and Postgres; the application container reports healthy via Actuator.
- Flyway migrations are applied on application startup.
- jOOQ classes are generated against the compose DB and committed to the repository.
- `./gradlew build` passes without a running DB, including `spotlessCheck` and Testcontainers integration tests.

# Tasks
- #7 Init an empty Spring Boot app
- #8 Init Docker Compose with Postgres and test infrastructure (depends on #7)
- #9 Init Flyway migrations with a placeholder table (depends on #8)
- #10 Init jOOQ code generation against compose DB (depends on #9)
- #11 Drop placeholder table and regenerate jOOQ classes (depends on #10)
