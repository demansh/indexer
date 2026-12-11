---
id: 15
title: Implement index plan repository and list loading
status: done
tags: [discovery]
created: 2026-12-09
---

# Scope
Data access for `index_plan` and Step 1 of the clearance: load the site list into the table. Depends on #12, #13.

# Decision
The repository is shaped by what the clearance needs, not by generic CRUD. Validation of input lines lives in the
loader (see #13); no separate generic service layer is introduced.

# Versions
- jOOQ classes from #13; no new libraries

# Requirements
## Repository
- Batch insert of domains with `on conflict (domain) do nothing`; returns the number of inserted rows.
- Fetch the next batch of pending rows (`clearance_status is null`) with `id > lastId`, ordered by `id`, limited
  by batch size (keyset pagination, so rows in flight are not fetched twice).
- Save the result of one site in a single update: `canonical_url`, `robots_txt_url`, `clearance_status`,
  `clearance_error`, `last_clearance_at`.

## Loader
- Input: a text file with one domain per line (`docs/small-sites.txt` or `docs/top-1m.txt`).
  The path comes from property `indexer.clearance.input-file`.
- Trim and lowercase each line and skip empty lines.
- Stream the file and insert in batches (property, default 5,000 rows); do not read the whole file into memory.
- Log the number of read lines and inserted rows.

# Acceptance criteria
- An integration test (Testcontainers) loads a small file twice: the second load inserts nothing and creates no
  duplicates.
- Mixed-case lines, surrounding spaces and empty lines are normalized or skipped.
- Fetching pending rows returns only rows without a status, in `id` order, after the given `id`.
- Saving a result updates exactly one row with all clearance columns.
- `./gradlew build` passes.
