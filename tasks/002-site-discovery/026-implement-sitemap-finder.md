---
id: 26
title: Implement sitemap finder
status: doing
tags: [discovery]
created: 2026-12-10
---

# Scope
The sitemap step of discovery (`docs/design.md`, steps 4–5): collect sitemap candidates of a site from robots.txt,
the homepage and guessed paths, validate each one and return the valid sitemaps. Depends on #21 (models),
#25 (robots rules and `Sitemap` lines).

# Decision
- Only real sitemaps count: XML `urlset` / `sitemapindex` and text lists. RSS/Atom feeds are rejected; a site
  without a real sitemap fails with `no_sitemap` (#27).
- Sources are tried in order of cost and stop early: if robots.txt gives at least one valid sitemap, the homepage
  and guessed paths are not examined.
- The homepage is not fetched again: the site check of discovery already read it (up to the limit of #19) and
  passes the final URL and the bytes read to this step.
- A `200` is not proof: every candidate is fetched and its format checked, since many sites answer any path with
  an HTML page.
- Hosts: a sitemap declared in robots.txt is accepted on any host (sitemaps.org allows cross-host submission via
  robots.txt). Candidates from the homepage or guessed paths are accepted only on the site host, with or without
  `www`; subdomains are rejected for now. Rejected candidates are counted, so the report of a real run shows
  whether a wider rule is worth it (open question in `docs/design-worker.md`).
- Sitemap indexes are not expanded here: only the kind is recorded (#20).
- jsoup parses the homepage head: regular expressions on HTML are fragile, and jsoup is the standard choice.
- Within `robots` and `html` every declared candidate is validated (a site may list several sitemaps); `guessed`
  stops at the first valid path, since one guess is enough and each costs a request.
- Host rules are checked before the request and again on the final URL after redirects; a candidate rejected
  before the request does not use the `max-candidates` budget. A fetch error counts as `not_sitemap`.
- The homepage comes from a new `SiteCheckService.inspect(domain)` (result plus final URL and bytes);
  `check(domain)` is unchanged, so the job keeps working until #27 switches to `inspect`.
- The finder properties are a separate record bound to the same `indexer.discovery` prefix, so the property names
  stay as specified without growing `DiscoveryProperties`.
- The XML root is read with StAX with DTDs and external entities disabled.

# Versions
- jsoup: the latest stable release from Maven Central at implementation time, pinned in the build.

# Requirements
## Sources
- `robots`: `Sitemap` URLs from #25.
- `html`: `<link rel="sitemap" href>` in the homepage bytes, resolved against the homepage final URL.
- `guessed`: `sitemap-paths` relative to the canonical root, default `/sitemap.xml`, `/sitemap_index.xml`,
  `/sitemap-index.xml`, `/sitemap.xml.gz`, `/wp-sitemap.xml`, `/sitemap.txt`; paths disallowed for us by the
  robots rules (#25) are skipped.
- The site check exposes the homepage final URL and bytes read; nothing else in it changes.

## Validation
- Fetch with redirects as in the site check; read at most `validation-read-limit` bytes (default 64 KiB).
- gzip is detected by magic bytes (not by name or `Content-Type`) and decompressed while reading.
- Kind by content: XML root `urlset` or `sitemapindex` in the sitemaps.org namespace; `text` when the first
  non-empty line is an absolute `http`/`https` URL and the body does not look like HTML. Anything else, feeds
  included, is rejected.
- At most `max-candidates` candidates are validated per site (default 20); the stored URL is the final URL after
  redirects; duplicates are collapsed by the priority of #21.

## Result
- The list of valid sitemaps (`FoundSitemap`, #21), possibly empty.
- Counters of rejected candidates: `subdomain`, `foreign_host`, `not_sitemap` (failed validation), `disallowed`
  (skipped by robots rules).
- `SitemapFinderService` with `DefaultSitemapFinderService`; properties under `indexer.discovery.*`.

# Acceptance criteria
- Tests against a mock HTTP server:
  - a valid sitemap from robots.txt stops the search: guessed paths are not requested;
  - `<link rel="sitemap">` in the homepage bytes is found when robots.txt has no `Sitemap` lines, without a new
    homepage request;
  - a guessed path answering `200` with an HTML page is rejected; one disallowed by robots.txt is not requested;
  - gzip, `sitemapindex` and text candidates get the right kind; an RSS or Atom feed is rejected;
  - a robots-declared sitemap on another host is accepted; a guessed or HTML one on another host or on a
    subdomain is rejected and counted;
  - nothing valid gives an empty list;
  - no more than `max-candidates` requests for validation per site.
- `./gradlew build` passes.
