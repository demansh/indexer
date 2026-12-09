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

# Acceptance criteria
- The run on 1,000 domains finishes without manual intervention.
- Every one of the 1,000 rows has `clearance_status` and `last_clearance_at` set.
- The report with the numbers above is in the PR description.
