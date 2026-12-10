---
id: 17
title: Run clearance on 1000 real domains and report results
status: doing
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
- All settings, the clearance limits included, live in `application.yaml`; a change means rebuilding the jar and
  the image. Clearance stays disabled by default with no input file. `.env` keeps only `DB_PASSWORD`, and `.env.example` only its placeholder. DB name, user and ports are fixed
  in `compose.yaml` and `application.yaml`.
- The compose service `app` is renamed to `api` and always runs the `api` role.
- A new compose service `discovery` runs the `discovery` role from the same image, in the compose profile
  `discovery`: it starts only with `docker compose --profile discovery up`. Only one instance may run.
- `discovery` sets `INDEXER_CLEARANCE_ENABLED=true` and `INDEXER_CLEARANCE_INPUT_FILE=file:/data/sample-1000.txt`;
  the git-ignored host directory `./data` is mounted read-only at `/data`. The file is a seeded random sample of the
  filtered list made by `scripts/sample-sites.sh`.
- `indexer.clearance.user-agent` is a real bot name with a contact URL.
- The run starts on an `index_plan` with no other rows, so the report covers exactly the 1,000 domains.
- README: how to start the run in compose and how to watch progress (`docker compose logs -f discovery`, the admin
  API of `api`); `scripts/clearance-report.sql` gives the numbers.

# Decision
- Two services instead of switching the role of one: the admin API in `api` watches the run in `discovery`.
- Configuration in `application.yaml` instead of passing every setting through `.env` and `compose.yaml`: the project
  runs only locally and rebuilds in seconds. The DB password stays in `.env` so that it is never committed.
- Enabling the job and the input file stay out of `application.yaml`: enabled by default, the job starts in every
  `discovery`-role Spring test and races with it. They are wiring of the `discovery` service, set next to its mount.

# Acceptance criteria
- `docker compose up` without a profile starts only `db` and `api`, and no clearance runs.
- The run is started with `docker compose --profile discovery up`, without editing `compose.yaml`.
- The run on 1,000 domains finishes without manual intervention.
- Every one of the 1,000 rows has `clearance_status` and `last_clearance_at` set.
- The report with the numbers above is in the PR description.
