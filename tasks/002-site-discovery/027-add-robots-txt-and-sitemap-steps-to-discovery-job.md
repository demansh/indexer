---
id: 27
title: Add robots.txt and sitemap steps to discovery job
status: done
tags: [discovery]
created: 2026-12-10
---

# Scope
Complete the discovery job: after the site check, run the robots.txt step (#25) and the sitemap step (#26), decide
the result of the site and save everything observed atomically. Depends on #21, #23, #24, #25, #26.

# Decision
- A site is `success` only when it is alive, has a valid robots.txt and at least one real sitemap. No sitemap gives
  `failed` / `no_sitemap`, a permanent error (#24).
- Each step writes only what it observed: a site that fails before a step keeps the data of that step from the
  previous run (robots.txt row, sitemaps), so a short outage does not wipe it.
- HTTP requests run outside the transaction; a DB connection is taken only for the save of one site.
- The site check is back to its own job: canonical root and homepage (`SiteCheckOutcome`). The robots.txt step
  moved out of it into `SiteDiscoveryService`, which runs the HTTP steps of one site and returns a
  `SiteObservation`; `DiscoverySaveService` writes it in one `@Transactional` call.
- The stored robots.txt is read before the HTTP steps in a short read of its own: the validators and, for a `304`,
  the body are needed, and no connection is held while waiting for the network.
- A `304` whose stored copy disappeared before the save fails the save (rolled back, the site stays due).
- The admin endpoint is `GET /admin/index-plan/{id}/discovery` (API role, repositories directly); robots.txt is
  returned without its body.

# Versions
No new dependencies beyond #25 and #26.

# Requirements
## Flow
- For each due site: site check (canonical root and homepage), then the robots.txt step (#25), then the sitemap
  step (#26). The first failing step ends the site with its reason.
- An empty list from the sitemap step gives `failed` / `no_sitemap`.
- Save in one transaction:
  - the site result and the next time (#24);
  - the observed robots.txt state when the robots.txt step ran (new result or `304` confirmation, #23);
  - the sitemaps when the sitemap step ran (merge, #21; an empty list deletes the earlier sitemaps).
- An unexpected exception for one site is saved as `failed` / `internal`; an interrupted site is not saved.

## Running
- Properties stay under `indexer.discovery.*` (#24, #25, #26).
- Progress log per pass: processed, success, failed by step (site, robots, `no_sitemap`), rejected sitemap
  candidates by reason (#26), rate per second.
- A new admin endpoint returns the sitemaps and robots.txt metadata of one site.
- `scripts/discovery-report.sql`: sitemaps per site, breakdown by `source` and `kind`, share of `no_sitemap`.

# Acceptance criteria
- Integration test (Testcontainers, mock HTTP server, fixed clock): sites end with the expected status, sitemaps
  and robots rows; a site without a sitemap ends `failed` / `no_sitemap` and its earlier sitemaps are deleted.
- A site that fails the site check on a re-check keeps its robots row and sitemaps.
- A second pass after `recheck-after` sends a conditional robots request and keeps the `id` of every sitemap row.
- A failure while saving sitemaps rolls back the robots row and the result of that site.
- `./gradlew build` passes.
