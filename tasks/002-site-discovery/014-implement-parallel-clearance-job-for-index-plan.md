---
id: 14
title: Implement parallel clearance job for index plan
status: todo
tags: [discovery]
created: 2026-12-09
---

# Scope
A job in the `discovery` role that loads the site list (#15) and checks every pending site with the site checker
(#16), many sites in parallel on virtual threads, and saves each result. Depends on #15, #16.

# Decision
One virtual thread per site, with concurrency limited by a semaphore rather than by a thread pool: the work is
I/O-bound and blocking code stays simple. Pending rows are fetched by keyset (`id > lastId`), so rows still in
flight are not fetched again.

# Versions
- Java 25 virtual threads, jOOQ; no new libraries

# Requirements
## Flow
- On start: load the input file (#15), then process pending rows in batches by `id` (batch size from a property).
- For each row: take a semaphore permit, start a virtual thread, run the checker (#16), save the result in a
  single update (#15), release the permit in `finally`.
- Stop when a batch returns no rows; wait for sites in flight before finishing.
- An unexpected exception for one site is recorded as `failed` with reason `internal` and does not stop the job.

## Limits
- Total concurrency comes from a property (default 200 in-flight sites).
- DB connection pool size is configured so writers do not starve; document the chosen value.

## Running
- Starts only in the `discovery` role when `indexer.clearance.enabled=true`.
- The job can be restarted: after a crash it continues with pending rows, and finished rows are never re-checked.
- Log progress every N sites (property): processed, success, failed, rate per second.
- Stops gracefully on application shutdown: no new sites start, sites in flight finish or stay pending.

# Acceptance criteria
- Running the job twice on the same file creates no duplicate rows and does not re-check finished sites.
- An integration test (Testcontainers) loads a small file and processes it against a mock HTTP server:
  every row ends with a status, and the successes and failures match the mock setup.
- A test shows that at most the configured number of sites is in flight at once.
- The job does not start in other roles or when `indexer.clearance.enabled` is not `true`.
- `./gradlew build` passes.
