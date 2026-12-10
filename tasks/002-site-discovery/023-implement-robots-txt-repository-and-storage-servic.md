---
id: 23
title: Implement robots.txt repository and storage service
status: done
tags: [discovery]
created: 2026-12-10
---

# Scope
Data access and the service layer for `site_robots`: save the result of a robots.txt fetch, confirm an unchanged
file after `304`, load the stored file and tell whether it needs a refresh. Fetching and parsing robots.txt are
separate tasks and use this layer. Depends on #22.

# Decision
- The service computes `content_hash` and decides whether the state changed; the repository only reads and writes.
- Save methods join an outer transaction if there is one, so the discovery job (#27) can save the site result,
  robots.txt and the sitemaps (#21) of a site atomically.
- The refresh rule lives in the service, with the maximum age as a property, so the Index Worker and a repeated
  discovery use the same rule.
- Effective access for statuses other than 2xx, 4xx and 5xx (a final 1xx or 3xx after redirects) is `allow_all`,
  the same as 4xx: such a robots.txt cannot be read, and the server did not report its own failure.
- `RobotsFetchResult.response` drops the body of a non-2xx response, so the fetcher can pass whatever it read.
- A `304` that does not return `ETag` or `Last-Modified` keeps the stored value instead of clearing it.
- `RobotsStorageService` also has `isStale(StoredRobots)`, so a caller that already loaded the row can apply the
  refresh rule without a second query. The service runs in the `discovery` role, like the sitemap service, because
  the `Clock` bean exists only there; the Index Worker will add its own `Clock` when it needs the service.

# Versions
- jOOQ classes from #22, Spring transactions from the existing setup; no new libraries

# Requirements
## Models (`com.dem.indexer.db.repo.model`)
- `RobotsFetchResult`: final URL, then either an HTTP status with an optional body, `body_truncated`, `ETag` and
  `Last-Modified`, or a fetch error. Factory methods keep it consistent with the constraints of #22.
- `StoredRobots`: all columns of `site_robots`, and the effective access derived from the status:
  `rules` (2xx), `allow_all` (4xx), `disallow_all` (5xx or a fetch error).

## Repository
- `SiteRobotsRepository` with `DefaultSiteRobotsRepository`:
  - upsert one row by `index_plan_id` (`insert ... on conflict do update`);
  - update only `fetched_at`, `etag` and `last_modified` of one row (`304`);
  - fetch the row of one site, empty if there is none.

## Service (`com.dem.indexer.discovery.service`)
- `RobotsStorageService` with `DefaultRobotsStorageService`:
  - save a fetch result: compute the hash; set `changed_at` to now when the row is new or the status or hash
    differs, otherwise keep it; `fetched_at` is always now;
  - confirm a not-modified file: update `fetched_at` and the validators returned with `304`;
  - load the stored robots.txt of a site;
  - tell whether a site needs a refresh: no row, or `fetched_at` older than `max-age`.
- Time comes from an injected `Clock`.
- Property `indexer.robots.max-age`, default `24h`, in `application.yaml`.

# Acceptance criteria
- Integration tests (Testcontainers):
  - saving a 2xx result stores the body and its SHA-256, and `fetched_at` = `changed_at`;
  - saving the same body again moves `fetched_at` and keeps `changed_at`;
  - saving a different body or a different status moves both;
  - confirming `304` moves only `fetched_at` and updates the validators;
  - a 404 result and a fetch error are stored without a body;
  - saving robots.txt and the sitemaps (#21) in one outer transaction rolls back both on failure.
- Unit tests cover the effective access by status (200, 404, 503, fetch error) and the refresh rule at the
  boundary of `max-age`.
- `./gradlew build` passes.
