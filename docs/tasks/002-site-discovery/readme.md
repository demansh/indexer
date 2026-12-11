---
id: 2
title: Site Discovery
status: todo
tags: []
created: 2026-12-08
---

# Goal
Build the index plan: a list of small sites with a known canonical root URL, robots.txt and sitemaps, ready for
crawling, and keep it up to date with a scheduled discovery job (see `docs/design.md`, "Site Discovery").

# Definition of Done
- `index_plan` contains the source list, and every site has been discovered at least once with a recorded result
  and a next discovery time (or retired).
- At least 10,000 sites have `discovery_status = success`: alive, with a valid robots.txt and at least one real
  sitemap. With about 53% alive sites (#17) and an unknown share of them with a sitemap, the input list needs
  about 40,000 domains; the real share is measured on the first run.

# Tasks
- #12 Prepare list of sites for index plan
- #13 Create a storage for index plan (depends on #11)
- #15 Implement index plan repository and list loading (depends on #12, #13)
- #16 Implement site checker for clearance (depends on #12)
- #14 Implement parallel clearance job for index plan (depends on #15, #16)
- #17 Run clearance on 1000 real domains and report results (depends on #14)
- #18 Add admin endpoint for paged index plan state (depends on #13, #15)
- #19 Accept oversized homepage and robots.txt in site checker (depends on #16; found by #17)
- #24 Turn clearance into scheduled discovery (depends on #14, #19)
- #20 Create a storage for sitemaps of index plan sites (depends on #13)
- #21 Implement sitemap repository and storage service (depends on #20)
- #22 Create a storage for robots.txt of index plan sites (depends on #13)
- #23 Implement robots.txt repository and storage service (depends on #22)
- #25 Implement robots.txt step of discovery (depends on #19, #23, #24)
- #26 Implement sitemap finder (depends on #21, #25)
- #27 Add robots.txt and sitemap steps to discovery job (depends on #21, #23, #24, #25, #26)

Clearance (#14–#17) was merged into discovery by #24; those tasks keep the old name as history.
