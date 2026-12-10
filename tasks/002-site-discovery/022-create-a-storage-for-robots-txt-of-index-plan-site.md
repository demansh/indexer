---
id: 22
title: Create a storage for robots.txt of index plan sites
status: todo
tags: [discovery]
created: 2026-12-10
---

# Scope
Storage for the robots.txt of each site: the raw file and the metadata of its last fetch, so that discovery can
read `Sitemap` lines and the Index Worker can apply Allow/Disallow and Crawl-delay without parsing on every URL.
Add a Flyway migration and regenerate the jOOQ classes. Depends on #13.

# Decision
- Store the raw body, not parsed rules: the parser may change or be replaced by a library, and re-parsing stored
  text is cheap (once per site before a crawl). Parsed values are derived and are not stored.
- A separate table, one row per site, instead of columns in `index_plan`: bodies are large and the queue scans of
  `index_plan` stay narrow.
- The HTTP status or the fetch error is stored next to the body: RFC 9309 maps 2xx to the rules of the file,
  4xx to "allow all" and 5xx or an unreachable server to "disallow all" for now.
- `fetched_at` and `changed_at` are separate: a conditional request answered with `304` confirms the file without
  changing it, and the 24 h cache age (RFC 9309) counts from the last confirmation.

# Versions
- Postgres 18, Flyway and jOOQ from the existing build setup (see #9, #10)

# Requirements
## Table `site_robots`
| Column           | Type          | Null | Meaning                                                              |
|------------------|---------------|------|----------------------------------------------------------------------|
| `index_plan_id`  | `bigint`      | no   | primary key, foreign key to `index_plan(id)` with `on delete cascade` |
| `url`            | `text`        | no   | final URL of robots.txt after redirects                              |
| `http_status`    | `integer`     | yes  | final HTTP status; null when no response was received                |
| `fetch_error`    | `text`        | yes  | short reason when no response was received (`dns`, `timeout`, ...)   |
| `body`           | `text`        | yes  | file content up to the read limit (#19); set only for 2xx            |
| `body_truncated` | `boolean`     | no   | the body was cut at the read limit; default `false`                  |
| `content_hash`   | `text`        | yes  | SHA-256 of `body` in hex; set together with `body`                   |
| `etag`           | `text`        | yes  | `ETag` header as received                                            |
| `last_modified`  | `text`        | yes  | `Last-Modified` header as received, sent back verbatim               |
| `fetched_at`     | `timestamptz` | no   | time of the last fetch, `304` included                               |
| `changed_at`     | `timestamptz` | no   | time the stored state (status or body) last changed                  |

- Check constraint: exactly one of `http_status` and `fetch_error` is set.
- Check constraint: `body` is set if and only if `http_status` is between 200 and 299.
- Check constraint: `content_hash` is set if and only if `body` is set.
- No extra index: rows are read by primary key.

## Code generation
- Regenerate jOOQ classes as described in `README.md` and commit `src/generated`.

# Acceptance criteria
- A new migration (next free version) applies on a clean DB and on top of the previous ones with existing rows.
- jOOQ classes for `site_robots` exist in `com.dem.indexer.db` and compile.
- An integration test (Testcontainers) checks that:
  - a 2xx row with a body and a 404 row without a body can be inserted;
  - a second row for the same site and a row for a missing site are rejected;
  - a row with both or neither of `http_status` and `fetch_error` is rejected;
  - a 2xx row without a body and a 4xx row with a body are rejected;
  - deleting a site deletes its robots row.
- `./gradlew build` passes.
