---
id: 13
title: Create a storage for index plan
status: todo
tags: [discovery]
created: 2026-12-09
---

# Scope
Create the `index_plan` table that holds the list of sites to index and the result of the data clearance (#14).
Add a Flyway migration and regenerate the jOOQ classes. Depends on #11.

# Versions
- Postgres 18, Flyway and jOOQ from the existing build setup (see #9, #10)

# Requirements
## Table `index_plan`
| Column               | Type          | Null | Meaning                                                            |
|----------------------|---------------|------|--------------------------------------------------------------------|
| `id`                 | `bigint`      | no   | identity, primary key                                              |
| `domain`             | `text`        | no   | site name as in the source list (`example.com`), unique, lowercase |
| `canonical_url`      | `text`        | yes  | full root URL after redirects: `https://www.example.com/`          |
| `robots_txt_url`     | `text`        | yes  | final URL of robots.txt after redirects                            |
| `last_clearance_at`  | `timestamptz` | yes  | time of the last clearance attempt; null = never attempted         |
| `clearance_status`   | `text`        | yes  | `success` or `failed`; null = never attempted                      |
| `clearance_error`    | `text`        | yes  | short failure reason (e.g. `dns`, `timeout`, `http_503`, `not_html`) |
| `created_at`         | `timestamptz` | no   | default `now()`                                                    |

- `domain` is unique so loading the list is idempotent (`insert ... on conflict do nothing`).
- Check constraint: `clearance_status in ('success', 'failed')`.
- Check constraint: `clearance_status` and `last_clearance_at` are either both null or both set.
- Partial index on `id` where `clearance_status is null`, so the job can fetch pending rows quickly.
- Lowercase `domain` is enforced by the loader (#14), not by the DB.

## Code generation
- Regenerate jOOQ classes as described in `README.md` and commit `src/generated`.

# Acceptance criteria
- A new migration `V3__create_index_plan_table.sql` applies on a clean DB and on top of V2.
- jOOQ classes for `index_plan` exist in `com.dem.indexer.db` and compile.
- An integration test (Testcontainers) checks that:
  - a row with only `domain` can be inserted;
  - a duplicate `domain` is rejected;
  - a status other than `success`/`failed` is rejected.
- `./gradlew build` passes.
