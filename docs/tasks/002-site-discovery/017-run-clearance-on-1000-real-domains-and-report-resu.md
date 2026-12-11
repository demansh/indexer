---
id: 17
title: Run clearance on 1000 real domains and report results
status: done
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
- The report with the numbers above is in this task (section Report).

# Report
### Summary
- 533 / 1,000 sites passed (53.3%); every row has `clearance_status` and `last_clearance_at` (0 incomplete).
- 1,000 sites in 68.9 s, 14.5 sites/s at concurrency 200.
- Manual check of 23 failed sites: most failures are real (dead, blocked or no robots.txt).
- One systematic checker problem: `too_large` rejects working sites with homepages over 1 MiB.

### Run
- Input: `data/sample-1000.txt`, seeded (17) random sample of `docs/small-sites.txt` (top 50k skipped, big
  sites and wikis filtered out). Started on an empty `index_plan` via `docker compose --profile discovery up`.
- Settings: defaults from `application.yaml` (concurrency 200, connect 5s, headers 10s, body 10s).

### Results
| Status  | Sites | %    |
|---------|------:|-----:|
| success |   533 | 53.3 |
| failed  |   467 | 46.7 |

| Reason (`clearance_error`) | Sites | % of failed |
|----------------------------|------:|------------:|
| `http_403`                 |    99 |        21.2 |
| `dns`                      |    93 |        19.9 |
| `robots_http_404`          |    73 |        15.6 |
| `foreign_host`             |    63 |        13.5 |
| `connect`                  |    33 |         7.1 |
| `robots_html`              |    21 |         4.5 |
| `too_large`                |    18 |         3.9 |
| `http_404`                 |    16 |         3.4 |
| `timeout`                  |    10 |         2.1 |
| `tls`                      |     7 |         1.5 |
| other `http_*` (5xx, 4xx, 204) |  25 |         5.4 |
| other `robots_*`           |     4 |         0.9 |
| `not_html`, `too_many_redirects`, `bad_redirect` | 5 | 1.1 |

Timing: 68.9 s wall time, 14.5 sites/s. The tail is long: a dead site tries up to 4 candidate URLs
(https/http × bare/www), each with up to 5 s connect + 10 s headers. At this rate the full list (946k) takes ~18 h.

### Manual check of failed sites (curl, bot UA vs browser UA)
- `too_large` — false negatives: flabelus.com (1.9 MB), kawbet.online (1.8 MB), bknmu.edu.in (19.5 MB) are working
  HTML sites. The homepage is rejected when it exceeds 1 MiB, although only the start of the body is needed.
- `http_403`, `http_503` — correct: bonprix.gr, annemaryfashion.com, i879.com answer the same to a browser UA
  (WAF/bot protection by IP or TLS fingerprint).
- `http_404` — obi.hu answers 404 to the bot UA and 200 to a browser UA: UA-based blocking, rare; an e-commerce
  site, excluded by #12 anyway.
- `foreign_host` — correct per the rules: uluckyplus4b.com → uluckyplus5a.com (mirror), ahalab.io →
  ahacreator.com (rebrand), pages06.net → marketing "not found" page. The redirect target may itself be a valid site.
- `robots_http_404`, `robots_html` — correct: openinterpreter.com, monetary.co, sodiedoces.com.br, instalogik.pl
  have no robots.txt; postaldb.net serves an HTML page for it.
- `connect`, `dns` — correct: isere.fr, dlsserve.com time out also after 15 s; hive.co.uk, btctrk.com do not resolve.
- Results drift between runs: hive.co.uk (`http_403` in the run) and btctrk.com (`http_404`) no longer resolve.

### Follow-ups
- #19 Accept oversized homepage and robots.txt in site checker: the size limit caps reading instead of failing.

### Considered, kept as is
- A missing robots.txt stays a failure (#12 requires it), although RFC 9309 reads it as "allow all".
- `foreign_host` stays a failure; redirect targets are not added to the plan.
