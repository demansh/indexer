---
id: 9
title: Init Flyway migrations with a placeholder table
status: done
tags: [prepare]
created: 2026-12-08
---

# Scope
Set up Flyway schema migrations applied on application startup. Depends on #8.

# Versions
- Flyway (`flyway-core`, `flyway-database-postgresql`): versions from the Spring Boot BOM

# Requirements
- Migrations live in `src/main/resources/db/migration`, naming `V<n>__<description>.sql`.
- `V1__create_placeholder_table.sql` creates a regular (not `TEMPORARY`) table `placeholder`:
  - `id bigint generated always as identity primary key`
  - `name text not null`
  - `created_at timestamptz not null default now()`
- The table exists only to verify the Flyway + jOOQ chain. It is removed later by a new migration
  when the first real table appears (story #2). Applied migrations are never edited.
- Postgres `TEMPORARY` tables must not be used: they are session-scoped and invisible to jOOQ codegen.

# Decision
Migrations run on startup in every role with the single configured DB user; Flyway's Postgres lock makes
concurrent startups safe. Per-role DB users with grants are deferred until real tables exist (story #2).

# Acceptance criteria
- On `docker compose up`, the app applies `V1`; `flyway_schema_history` contains it.
- Restarting the app does not re-apply migrations.
- An integration test (Testcontainers) checks that table `placeholder` exists after startup.
