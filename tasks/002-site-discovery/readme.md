---
id: 2
title: Site Discovery
status: todo
tags: []
created: 2026-12-08
---

# Goal
Build the index plan: a list of small sites with a known canonical root URL and robots.txt, ready for sitemap
discovery and crawling (see `docs/design.md`, "Site Discovery").

# Definition of Done
- `index_plan` contains the source list, and every site has been checked once with a recorded result.
- At least 10,000 sites have `clearance_status = success`.

# Tasks
- #12 Prepare list of sites for index plan
- #13 Create a storage for index plan (depends on #11)
- #15 Implement index plan repository and list loading (depends on #12, #13)
- #16 Implement site checker for clearance (depends on #12)
- #14 Implement parallel clearance job for index plan (depends on #15, #16)
- #17 Run clearance on 1000 real domains and report results (depends on #14)
- #18 Add admin endpoint for paged index plan state (depends on #13, #15)
- #19 Accept oversized homepage and robots.txt in site checker (depends on #16; found by #17)
