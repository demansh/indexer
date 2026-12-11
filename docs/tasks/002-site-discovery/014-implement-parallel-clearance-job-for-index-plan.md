---
id: 14
title: Implement parallel clearance job for index plan
status: done
tags: [discovery]
created: 2026-12-09
---

# Scope
A job in the `discovery` role that loads the site list (#15) and checks every pending site with the site checker
(#16), many sites in parallel on virtual threads, and saves each result. Depends on #15, #16.

# Decision
- One virtual thread per site, with concurrency limited by a semaphore rather than by a thread pool: the work is
  I/O-bound and blocking code stays simple. Pending rows are fetched by keyset (`id > lastId`), so rows still in
  flight are not fetched again.
- The job starts after `ApplicationReadyEvent` on its own thread, so readiness and health work during a run.
  When it finishes, the process keeps running; completion is visible in the log and the database.
- The job is designed for a single instance of the `discovery` role; two instances would check rows twice.
- Hikari pool: `maximum-pool-size` 20, `connection-timeout` 10 s. A connection is taken only for the short
  `UPDATE` of one result, never for the duration of HTTP requests, so 20 connections serve 200 in-flight sites.
- One shared `HttpClient` bean for the whole job: virtual-thread executor, HTTP/1.1 (predictable on small sites),
  `Redirect.NEVER` (redirects are handled by #16), connect timeout from #16 properties.

# Versions
- Java 25 virtual threads, jOOQ; no new libraries

# Requirements
## Flow
- On start: load the input file (#15) every time (the load is idempotent), then process pending rows in batches
  by `id`.
- `indexer.clearance.input-file` has no default: remove the `top-1m` default from `application.yaml`; if the
  property is not set, the job fails to start with a clear message.
- For each row: take a semaphore permit, start a virtual thread, run the checker (#16), save the result in a
  single update (#15), release the permit in `finally`.
- Stop when a batch returns no rows; wait for sites in flight, then log the totals.
- `last_clearance_at` comes from an injected `Clock`.

## Errors
- An unexpected exception from the checker for one site is recorded as `failed` with reason `internal` and does
  not stop the job.
- An interrupted site (see Shutdown) is not saved and stays pending; this is an exception to the `internal` rule.
- If saving a result fails, the row stays pending and the error is logged. After `max-consecutive-db-errors`
  failed saves in a row the job stops as on shutdown. A failed fetch of pending rows stops the job at once.
- A row left pending after a failed save is not retried in the same run (keyset); a restart picks it up.

## Shutdown
- On application shutdown no new sites start; sites in flight get `shutdown-grace-period` to finish, then their
  threads are interrupted and they stay pending.

## Properties (`indexer.clearance.*`)
- `enabled` (default `false`), `input-file` (no default), `fetch-batch-size` (1000), `concurrency` (200
  in-flight sites), `progress-log-every` (1000 sites), `shutdown-grace-period` (20s),
  `max-consecutive-db-errors` (10).

## Running
- Starts only in the `discovery` role when `indexer.clearance.enabled=true`.
- The job can be restarted: after a crash it continues with pending rows, and finished rows are never re-checked.
- Log progress every `progress-log-every` sites: processed, success, failed, rate per second.

# Acceptance criteria
- Running the job twice on the same file creates no duplicate rows and does not re-check finished sites.
- An integration test (Testcontainers) loads a small file and processes it against a mock HTTP server, with the
  #16 candidate strategy overridden in the test context: every row ends with a status, and the successes and
  failures match the mock setup.
- A test shows that at most `concurrency` sites are in flight at once.
- A checker exception gives `failed`/`internal` and the job continues.
- On shutdown, sites still in flight after the grace period stay pending (`clearance_status is null`).
- After `max-consecutive-db-errors` failed saves the job stops; the affected rows stay pending.
- The job does not start in other roles or when `indexer.clearance.enabled` is not `true`.
- Readiness is `UP` while the job is running.
- `./gradlew build` passes.
