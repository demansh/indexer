---
id: 16
title: Implement site checker for clearance
status: todo
tags: [discovery]
created: 2026-12-09
---

# Scope
A component that checks one site: given a domain, it finds the canonical root URL and robots.txt and returns a
result. No database and no concurrency. Depends on #12.

# Decision
Redirects are followed manually, not by `HttpClient.Redirect`: the built-in policy does not follow https→http and
hides intermediate hops, while manual handling gives control over the hop limit and the final URL.

# Versions
- `java.net.http.HttpClient` from Java 25; no new libraries

# Requirements
## Result
- Fields: `canonicalUrl`, `robotsTxtUrl`, status (`success` or `failed`) and a short error reason
  (e.g. `dns`, `connect`, `timeout`, `too_many_redirects`, `http_503`, `not_html`, `robots_404`, `robots_html`).

## Canonical URL
- Try `https://<domain>/`, then `https://www.<domain>/`, then the same two with `http://`.
- Follow at most 5 redirects; more is `too_many_redirects`.
- The first answer that ends with 200 and `Content-Type: text/html` gives `canonical_url`:
  scheme + host of the final URL + `/`.

## robots.txt
- `GET <canonical_url>robots.txt`, following redirects with the same limit.
- It counts only if it returns 200 with a non-HTML body (many sites serve an HTML stub on any path).
- Save the final URL as `robots_txt_url`.

## Limits
- Requests of one site are sequential: one request at a time.
- Connect timeout 5 s and request timeout 10 s, plus a deadline for reading the body.
- Read at most 1 MB of the homepage and 512 KB of robots.txt; stop reading after the limit.
- Descriptive `User-Agent` from a property. No retries.

# Acceptance criteria
- Unit tests use a mock HTTP server (JDK `HttpServer`) and cover:
  - https vs http and www vs bare domain;
  - a redirect chain, and too many redirects;
  - a non-HTML homepage;
  - robots.txt returning 404 or an HTML stub;
  - a timeout, including a slow body;
  - a body larger than the limit.
- `./gradlew build` passes.
