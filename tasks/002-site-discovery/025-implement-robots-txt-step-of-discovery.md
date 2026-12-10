---
id: 25
title: Implement robots.txt step of discovery
status: done
tags: [discovery]
created: 2026-12-10
---

# Scope
The robots.txt step of discovery (`docs/design.md`, step 3): fetch robots.txt of the site, conditionally when a
stored copy exists, validate it as the site check does today, turn the response into a `RobotsFetchResult` (#23)
and parse the file into rules and `Sitemap` lines. It replaces the robots.txt part of the site check (#16), so
robots.txt is fetched once per discovery. The parser is reused later by the Index Worker.
Depends on #19 (read limit), #23 (models and storage), #24 (rename).

# Decision
- Parse with crawler-commons (`SimpleRobotRulesParser`) instead of a handwritten parser: it handles user-agent
  groups, wildcards, Crawl-delay and `Sitemap` lines, and is used by production crawlers.
- The rules are needed in discovery too: the sitemap finder (#26) must not guess paths disallowed for us.
- The parsed rules are not stored (see #22): they are rebuilt from the stored body on demand.
- Validation stays as decided in #12 and #16: a site without a valid robots.txt fails. A `304` passes: the stored
  copy was valid.
- The fetcher of #16 accepts only `200` and returns no headers. It is generalized instead of copied: conditional
  request headers, and the final status and validators returned to the caller. The homepage check keeps its
  current behaviour.
- Validators are attached per redirect hop: only the request whose URL equals the stored `url` is conditional, so
  a stored final URL after a redirect still gets a `304`. They are sent only when the stored row has a body: a
  `304` for a stored error status has nothing to reuse. A `304` to a plain request fails as `robots_http_304`.
- Until #27 wires the step into the job, the site check delegates to the step without a stored row, so robots.txt
  is still fetched once and the job keeps its results. Any `2xx` now passes (the site check accepted only `200`).
- Truncation is detected exactly by reading one byte over the limit.

# Versions
- crawler-commons: the latest stable release from Maven Central at implementation time, pinned in the build.

# Requirements
## Fetching
- The robots.txt URL is determined from the canonical root as the site check does today; redirects follow the
  same rules.
- Send `If-None-Match` / `If-Modified-Since` only when `site_robots` has a row for the site and its `url` equals the
  robots.txt URL found now; otherwise send a plain request (the validators belong to another file).
- Map the response:
  - `304`: not modified; the stored body is used for parsing;
  - `2xx`: body read up to the limit of #19, `body_truncated` set when cut;
  - other status: no body;
  - no response (DNS, connect, timeout, TLS): a fetch error with the reason of `FetchFailure`.
- Body decoded as UTF-8 with replacement of invalid bytes (RFC 9309).
- The step fails with `robots_<reason>` exactly as the site check does today (non-2xx, HTML signature, fetch
  error); the observed `RobotsFetchResult` is returned in both cases, so the job can store it.

## Parsing
- `RobotsRules` built from a body and our User-Agent token (from `user-agent`, the product name before `/`):
  `isAllowed(url)`, `crawlDelay()` (optional) and `sitemapUrls()`.
- `Sitemap` URLs: absolute `http`/`https` only, relative ones resolved against the robots.txt URL, duplicates
  removed in file order, at most `max-robots-sitemaps` kept (the rest logged as dropped).

## Service (`com.dem.indexer.discovery.service`)
- `RobotsStepService` with `DefaultRobotsStepService`: run the step for a site with a known canonical root and
  return the outcome (success with rules, or failure reason) plus the observed fetch result. It does not save.
- Property `indexer.discovery.max-robots-sitemaps` (default 50).

# Acceptance criteria
- Tests against a mock HTTP server:
  - first fetch sends no validators; a second fetch with a stored row sends them, and `304` gives the stored body;
  - a stored row with a URL different from the current robots.txt URL gives a plain request;
  - `200`, `404`, `503`, an HTML body and a timeout give the same success or `robots_*` reason as the current
    site check, and the matching `RobotsFetchResult`;
  - a body over the limit is cut and marked truncated.
- Parser tests: rules for our token versus `*`, `Disallow: /` for us only, Crawl-delay, relative and duplicate
  `Sitemap` lines, the `max-robots-sitemaps` cap, an empty body.
- Existing site check and job tests pass after the fetcher is generalized and the robots.txt part is moved.
- `./gradlew build` passes.
