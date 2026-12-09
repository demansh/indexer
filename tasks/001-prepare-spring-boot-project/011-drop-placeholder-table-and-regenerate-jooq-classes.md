---
id: 11
title: Drop placeholder table and regenerate jOOQ classes
status: done
tags: [prepare]
created: 2026-12-08
---

# Scope
Remove the temporary `placeholder` table and the code that depends on it, leaving the project with an empty schema
and no generated table classes. Depends on #10.

# Decision
The table is dropped by a new migration, not by deleting V1: V1 is already applied in existing databases, and
Flyway validation fails on a missing applied migration.

# Versions
No new dependencies; Flyway and jOOQ versions stay as set in #9 and #10.

# Requirements
- New migration `V2__drop_placeholder_table.sql` drops table `placeholder`; V1 stays unchanged.
- jOOQ classes are regenerated via the workflow in `README.md` (compose DB → app applies migrations →
  `./gradlew jooqCodegen`); stale generated files are removed, not left behind.
- Tests that use `placeholder` are removed or rewritten:
  - `JooqPlaceholderTest` is replaced by a `DSLContext` smoke test that does not depend on any table.
  - `FlywayMigrationTest` checks that V1 and V2 are applied and `placeholder` does not exist.

# Acceptance criteria
- `src/generated/java` contains no table classes (no `tables` package, no `Tables`/`Keys` references to
  `placeholder`); only schema-level classes jOOQ emits for an empty `public` schema, if any.
- The compose DB has V2 recorded in `flyway_schema_history` and no `placeholder` table.
- No code outside migrations references `placeholder` (`grep -ri placeholder src` matches only `db/migration`).
- `./gradlew build` passes with Docker Compose stopped.
