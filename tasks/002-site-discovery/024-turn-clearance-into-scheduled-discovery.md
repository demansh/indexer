---
id: 24
title: Turn clearance into scheduled discovery
status: done
tags: [discovery]
created: 2026-12-10
---

# Scope
Clearance and sitemap discovery become one job named discovery (see #27 for the robots.txt and sitemap steps).
This task renames clearance to discovery and turns the one-off run into a schedule: every site gets the time of
its next discovery, successful sites are re-checked periodically, failed sites are retried by the kind of error,
and the job keeps running and processes sites as they become due. Includes the migration, jOOQ regeneration,
repository, service and job changes. Depends on #14, #19 (final set of failure reasons).

# Decision
- One job instead of separate clearance and sitemap discovery: both fetch the homepage and robots.txt of the same
  site, and both re-check about once a month. One status and one schedule per site keep the cycle simple.
- The schedule lives in the data (`next_discovery_at`), not in a scheduler: the project runs only while the laptop
  is on, and a run after downtime catches up with all overdue sites by itself, oldest first.
- Errors are split into transient and permanent. Transient ones (the server answered badly or did not answer in
  time) are retried soon at a fixed interval; permanent ones back off exponentially. After `max-failures` failures
  in a row a site is retired: it stays `failed` with no next time and is never checked again automatically.
  A manual revival is a later task.
- A failed re-check of a site that was `success` keeps its `canonical_url` and `robots_txt_url`: a short outage must
  not wipe what the Index Worker relies on. The site still turns `failed` and drops out of the worker queue.
- Tasks #14–#17 keep the old name: they are history.

# Versions
- Postgres 18, Flyway and jOOQ from the existing build setup; no new libraries

# Requirements
## Rename
- Columns: `clearance_status` → `discovery_status`, `clearance_error` → `discovery_error`, `last_clearance_at` →
  `last_discovery_at`, with their constraints and indexes.
- Code: `Clearance*` classes, beans and log messages → `Discovery*`; properties `indexer.clearance.*` →
  `indexer.discovery.*`; compose variables `INDEXER_CLEARANCE_*` → `INDEXER_DISCOVERY_*`.
- `scripts/clearance-report.sql` → `scripts/discovery-report.sql`; admin endpoint (#18) fields; README.

## Schedule columns (same migration, next free version)
- `next_discovery_at timestamptz` (null = due now if never attempted, never if retired) and
  `discovery_failures integer not null default 0` (consecutive failures).
- Check constraints: `discovery_failures >= 0`; a never-attempted row has no next time and zero failures.
- Backfill: `success` rows get `last_discovery_at + 30 days`; `failed` rows get `last_discovery_at + 1 day` and
  `discovery_failures = 1`, so every failure from #17 is retried once and then classified.
- Replace `index_plan_pending_idx` with an index of due rows on
  `(coalesce(next_discovery_at, timestamptz '1970-01-01 00:00:00+00'), id)` where
  `discovery_status is null or next_discovery_at is not null` (retired rows are excluded).
- Regenerate jOOQ classes and commit `src/generated`.

## Error classes
- Transient: `timeout`, `connect`, `http_429`, `http_5xx`, the same with the `robots_` prefix, and `internal`.
- Permanent: every other reason (`dns`, `tls`, other `http_4xx`, `foreign_host`, `not_html`, `robots_http_404`,
  `robots_html`, redirect errors, `no_sitemap` from #27, ...). An unknown reason is permanent.

## Next time
- `success`: `recheck-after`; the failure counter is reset to 0.
- Transient failure: `transient-retry-after`.
- Permanent failure: `permanent-retry-after × 2^(failures − 1)`, at most `max-retry-after`.
- When the counter reaches `max-failures`: no next time (retired).
- Every interval gets a random jitter of ±`jitter`; time from an injected `Clock`, randomness injectable.
- Properties `indexer.discovery.*`: `recheck-after` (30d), `transient-retry-after` (1d), `permanent-retry-after`
  (7d), `max-retry-after` (90d), `max-failures` (6), `jitter` (0.1), `idle-poll-interval` (5m).

## Repository and job
- Fetch due rows by keyset over `(next time, id)` within a pass bounded by the pass start: a saved row gets a next
  time in the future and is not fetched again in the same pass. This replaces the fetch of pending rows by `id`.
- Saving a result writes the status, error, times and counter in one update; on failure it does not overwrite a
  non-null `canonical_url` or `robots_txt_url`.
- Request an early re-check of one site: `next_discovery_at` becomes the current time (not null: for a checked row
  null means retired). Caller: the Index Worker. A retired row is not revived.
- The job loads the input file once at start, then runs passes over due rows. When a pass finds nothing, it waits
  `idle-poll-interval` and starts a new pass. Shutdown, concurrency and DB error handling stay as in #14.
- Progress log per pass: processed, success, failed, retired, rate per second.
- The admin endpoint shows `next_discovery_at` and `discovery_failures`.
- `scripts/discovery-report.sql` also reports retired sites and the number of sites due in the next 24 hours.

# Acceptance criteria
- The migration applies on top of the previous ones with the data of #17; the backfill matches the rules above.
- No `clearance` name is left in code, configuration, compose, scripts or README (old tasks excepted).
- Unit tests: classification of every reason in `FetchFailure` (with and without the `robots_` prefix), of
  `no_sitemap` and of an unknown one; next time for success, transient, permanent with growing failures, the cap
  and retirement; jitter bounds with a fixed random source.
- Integration tests (Testcontainers, mock HTTP server, fixed clock):
  - never-attempted rows are processed first, then overdue rows; rows due later and retired rows are not;
  - a row saved during a pass is not processed again in the same pass;
  - after the clock moves past the next time, the idle job picks the row up in the next pass;
  - a failed re-check of a `success` row keeps its URLs;
  - an early re-check makes a row due at once and does not revive a retired row.
- `./gradlew build` passes.
