---
id: 20
title: Create a storage for sitemaps of index plan sites
status: done
tags: [discovery]
created: 2026-12-10
---

# Scope
Storage for the sitemaps found by discovery: a new table `site_sitemap`. Add a Flyway migration and regenerate the
jOOQ classes. Depends on #13.

# Decision
- Sitemaps live in a separate table, not in an array or `jsonb` column of `index_plan`: every sitemap has its own
  source and format now, and later the Index Worker keeps per-sitemap state (ETag, Last-Modified, last fetch) in
  new columns of this table without touching `index_plan`.
- No separate sitemap status or schedule in `index_plan`: discovery is one job with one status and one schedule
  (#24), and a site without a real sitemap is `failed` / `no_sitemap` (#27).
- Only real sitemaps are stored: RSS/Atom feeds are not accepted (#26). Sitemap indexes are not expanded here;
  only the kind is recorded, the Index Worker expands indexes.

# Versions
- Postgres 18, Flyway and jOOQ from the existing build setup (see #9, #10)

# Requirements
## Table `site_sitemap`
| Column          | Type          | Null | Meaning                                                              |
|-----------------|---------------|------|----------------------------------------------------------------------|
| `id`            | `bigint`      | no   | identity, primary key                                                |
| `index_plan_id` | `bigint`      | no   | site, foreign key to `index_plan(id)` with `on delete cascade`       |
| `url`           | `text`        | no   | absolute final URL of the sitemap after redirects                    |
| `source`        | `text`        | no   | `robots`, `html` (`<link rel="sitemap">`) or `guessed`               |
| `kind`          | `text`        | no   | `urlset`, `sitemapindex` or `text`                                   |
| `created_at`    | `timestamptz` | no   | default `now()`                                                      |

- Unique `(index_plan_id, url)`: one sitemap is stored once per site, whatever the number of sources.
- Check constraints on the allowed values of `source` and `kind`.
- The foreign key index is covered by the unique constraint (leading column `index_plan_id`).
- The migration takes the next free version number.

## Code generation
- Regenerate jOOQ classes as described in `README.md` and commit `src/generated`.

# Acceptance criteria
- The migration applies on a clean DB and on top of the previous migrations with existing rows.
- jOOQ classes for `site_sitemap` exist in `com.dem.indexer.db` and compile.
- An integration test (Testcontainers) checks that:
  - a sitemap for an existing site can be inserted, and one for a missing site is rejected;
  - a duplicate `(index_plan_id, url)` is rejected;
  - a `source` or `kind` outside the allowed values is rejected;
  - deleting a site deletes its sitemaps.
- `./gradlew build` passes.
