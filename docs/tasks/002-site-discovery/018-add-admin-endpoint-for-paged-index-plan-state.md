---
id: 18
title: Add admin endpoint for paged index plan state
status: done
tags: [admin]
created: 2026-12-09
---

# Scope
An admin HTTP endpoint in the `api` role that returns the rows of `index_plan` page by page as JSON, to watch the
clearance results in a browser. No authentication. Depends on #13, #15.

# Decision
- JSON only; the browser's JSON viewer is enough. No filters, search or summary counts.
- Served only in the `api` role: it reads the shared DB, so it can be opened from a separate `api` instance while
  the `discovery` role runs clearance.
- No protection besides being an internal tool: no flag, no auth, port publishing unchanged.
- Offset paging (`page`, `size`) ordered by `id`: simple to navigate by hand; deep pages are acceptable for this
  table size.
- Code lives in a feature module `com.dem.indexer.admin` (`web` for the controller, `service`, `model`); reading
  goes through `IndexPlanRepository`.

# Versions
- Spring MVC, jOOQ; no new libraries

# Requirements
## Endpoint
- `GET /admin/index-plan?page=<n>&size=<n>`; `page` is zero-based (default `0`), `size` defaults to `50`, max `500`.
- Response:
  `{ "page", "size", "totalItems", "totalPages", "next", "items": [ ... ] }`.
- `next` is the absolute URL of the next page with the same `size`, built from the request; `null` on the last page
  and on a page past the end.
- Each item has every column of `index_plan`: `id`, `domain`, `canonicalUrl`, `robotsTxtUrl`, `clearanceStatus`
  (`success`, `failed` or `null` for pending), `clearanceError`, `lastClearanceAt`, `createdAt`; timestamps in
  ISO-8601, null values are present as `null`.
- Items are ordered by `id` ascending.

## Errors
- `page < 0`, `size < 1`, `size > 500` or a non-numeric value → `400` with a short message naming the parameter.
- A page past the end → `200` with an empty `items` list and the real totals.

## Data access
- `IndexPlanRepository` gets a page query (`limit`/`offset` by `id`) and a row count; one count and one page query
  per request.

# Acceptance criteria
- An integration test (Testcontainers) with a few rows in different states checks the JSON of the first page,
  a middle page, the last page, a page past the end, the totals and the `next` link.
- Defaults are applied when `page` and `size` are absent.
- Invalid `page` or `size` gives `400`.
- The endpoint is not available in the `discovery` and `worker` roles (`404`).
- README lists the endpoint with an example `curl`.
- `./gradlew build` passes.
