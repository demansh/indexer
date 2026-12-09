---
id: 17
title: Run clearance on 1000 real domains and report results
status: todo
tags: [discovery]
created: 2026-12-09
---

# Scope
Run the clearance job on real sites to validate the checker and tune limits before the full list.
Depends on #14.

# Versions
No new dependencies.

# Requirements
- Take 1,000 domains from the prepared list (#12) and run the job in the `discovery` role against the compose DB.
- Report in the PR:
  - share of `success` and the breakdown of `clearance_error` reasons;
  - total time and the rate per second;
  - notable false negatives found by a manual check of a sample of failed sites.
- If the report shows a systematic problem in the checker, create a follow-up task instead of fixing it here.

## Configuration
- `compose.yaml` passes every `indexer.clearance.*` variable to the `app` service (`INDEXER_CLEARANCE_ENABLED`,
  `INPUT_FILE`, `USER_AGENT`, timeouts, `FETCH_BATCH_SIZE`, `CONCURRENCY`, `PROGRESS_LOG_EVERY`,
  `SHUTDOWN_GRACE_PERIOD`, `MAX_CONSECUTIVE_DB_ERRORS`) with `${VAR:-}` so that unset variables keep the app
  defaults; `INDEXER_ROLE` still defaults to `api` and `INDEXER_CLEARANCE_ENABLED` to `false`.
- A host directory with site lists is mounted read-only into the `app` container (e.g. `./data:/data:ro`, the
  directory is git-ignored); the run uses `INDEXER_CLEARANCE_INPUT_FILE=file:/data/<name>.txt` with the 1,000 domains.
- `.env.example` lists the clearance variables with comments; `INDEXER_CLEARANCE_USER_AGENT` is a real bot name
  with a contact URL.
- The run starts on an `index_plan` with no other rows, so the report covers exactly the 1,000 domains.
- README: how to start the run in compose (variables, mounted file) and how to watch progress
  (`docker compose logs -f app`).

# Acceptance criteria
- With an unchanged `.env`, `docker compose up` starts the `api` role and no clearance runs.
- The run is started only through `.env` values and the mounted file, without editing `compose.yaml` or the image.
- The run on 1,000 domains finishes without manual intervention.
- Every one of the 1,000 rows has `clearance_status` and `last_clearance_at` set.
- The report with the numbers above is in the PR description.
