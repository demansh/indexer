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
- #14 Implement data clearance job for index plan (depends on #12, #13)
