---
id: 16
title: Implement site checker for clearance
status: done
tags: [discovery]
created: 2026-12-09
---

# Scope
A component that checks one site: given a domain, it finds the canonical root URL and robots.txt and returns a
result. No database and no concurrency. Depends on #12; reuses `ClearanceResult` from #15.

# Decision
- Redirects are followed manually, not by `HttpClient.Redirect`: the built-in policy does not follow https→http and
  hides intermediate hops, while manual handling gives control over the hop limit and the final URL.
- A working robots.txt is required for `success`, although `docs/design.md` treats a 4xx robots.txt as "crawl
  everything". This is a filter for selecting sites into the index plan, not a crawling rule.
- Candidate URLs are built by a separate strategy component (scheme, host, port), so tests can point the checker
  at a local mock server. Tests use plain http only; the https→http order is covered by the order of candidates.

# Versions
- `java.net.http.HttpClient` from Java 25; no new libraries

# Requirements
## Result
- Return `ClearanceResult` (`canonicalUrl`, `robotsTxtUrl`, status `success` or `failed`, short error reason).
- If the homepage is found but robots.txt fails, the result is `failed` and still carries `canonicalUrl`.

## Canonical URL
- Candidates in order: `https://<domain>/`, `https://www.<domain>/`, `http://<domain>/`, `http://www.<domain>/`.
- A candidate succeeds if its redirect chain ends with 200, an HTML media type (`text/html` or
  `application/xhtml+xml`, parameters such as `charset` ignored) and a final host equal to `<domain>` or
  `www.<domain>`. Intermediate hops may go to any host.
- The first successful candidate gives `canonical_url`: scheme + host of the final URL + `/`.
- If all candidates fail, record the error that got furthest; ties go to the earlier candidate. Order:
  `dns` < `connect` / `tls` < `timeout` < `http_<code>` / `too_many_redirects` / `bad_redirect`
  < `not_html` / `too_large` / `foreign_host`.

## Redirects
- Follow 301, 302, 303, 307, 308. Resolve `Location` against the current URL; only http and https are allowed.
- A 3xx without `Location` (or with an invalid one) is `bad_redirect`.
- At most 5 redirects per chain: each homepage candidate and robots.txt have their own limit. More is
  `too_many_redirects`; a redirect loop ends the same way.

## robots.txt
- `GET <canonical_url>robots.txt` with the same redirect rules; save the final URL as `robots_txt_url`.
- It counts only if it returns 200 and is not HTML. It is HTML if the media type is HTML or the body, after
  leading whitespace, starts with `<!doctype html` or `<html` (case-insensitive).
- Errors use the homepage codes with a `robots_` prefix: `robots_http_404`, `robots_http_503`, `robots_dns`,
  `robots_connect`, `robots_tls`, `robots_timeout`, `robots_too_many_redirects`, `robots_bad_redirect`,
  `robots_html`, `robots_too_large`.

## Limits
- Requests of one site are sequential: one request at a time. No retries.
- Properties under `indexer.clearance`: connect timeout (default 5 s), timeout until headers (default 10 s),
  body read deadline (default 10 s). A slow body past the deadline is `timeout`.
- Read at most 1 MB of the homepage and 512 KB of robots.txt. ~~A larger body is an error (`too_large`,
  `robots_too_large`)~~ — superseded by #19: a larger body is read up to the limit and the rest is cancelled.
- Descriptive `User-Agent` from the required property `indexer.clearance.user-agent`, no default.

# Acceptance criteria
- Unit tests use a mock HTTP server (JDK `HttpServer`) via the candidate strategy, short timeouts from properties,
  and assert the status and exact error reason for:
  - candidate order: https bare → https www → http bare → http www, first success wins;
  - a redirect chain with a relative `Location`, too many redirects, and a 3xx without `Location`;
  - a redirect that ends on a foreign host (`foreign_host`);
  - a non-HTML homepage, and `text/html; charset=utf-8` accepted;
  - choosing the furthest error when all candidates fail;
  - robots.txt returning 404, an HTML stub served as `text/plain`, and success with a redirect;
  - a robots.txt failure keeps `canonicalUrl`;
  - a timeout before headers and a slow body;
  - a homepage over 1 MB and robots.txt over 512 KB.
- `./gradlew build` passes.
