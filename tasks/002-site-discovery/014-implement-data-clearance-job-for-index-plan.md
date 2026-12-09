---
id: 14
title: Implement data clearance job for index plan
status: todo
tags: [discovery]
created: 2026-12-09
---

# Scope
A job in the `discovery` role that loads the site list into `index_plan` and checks every site:
it finds the canonical root URL, finds robots.txt and records success or failure. Depends on #12, #13.

# Versions
- Java 25 virtual threads, `java.net.http.HttpClient`, jOOQ; no new libraries

# Requirements
## Step 1. Load the list
- Input: a text file with one domain per line (`docs/small-sites.txt` or `docs/top-1m.txt`).
  The path comes from property `indexer.clearance.input-file`.
- Trim and lowercase each line and skip empty lines.
- Insert in batches (e.g. 5,000 rows) with `on conflict (domain) do nothing`, so loading again is safe.

## Step 2. Check pending sites
- Process rows where `clearance_status is null`, in batches by `id`.
- Finding the canonical URL:
  - try `https://<domain>/`, then `https://www.<domain>/`, then the same two with `http://`;
  - follow at most 5 redirects;
  - the first answer that ends with 200 and `Content-Type: text/html` gives `canonical_url`:
    scheme + host of the final URL + `/`.
- Finding robots.txt: `GET <canonical_url>robots.txt`, following redirects.
  It counts only if it returns 200 with a non-HTML body (many sites serve an HTML stub on any path).
  Save the final URL as `robots_txt_url`.
- Result:
  - `success` when both the homepage and robots.txt pass;
  - otherwise `failed` with a short reason in `clearance_error`;
  - always set `last_clearance_at`;
  - write the row in a single update.

## Limits and politeness
- One request at a time per site. Total concurrency comes from a property (default 200 in-flight sites),
  enforced with a semaphore over virtual threads.
- Connect timeout 5 s and request timeout 10 s. Read at most 1 MB of the homepage and 512 KB of robots.txt.
- Descriptive `User-Agent` from a property. No retries in this task: a failed site stays `failed`.

## Running
- Starts only in the `discovery` role when `indexer.clearance.enabled=true`.
- The job can be restarted: after a crash it continues with pending rows, and finished rows are never re-checked.
- Log progress every N sites: processed, success, failed, rate per second.

# Acceptance criteria
- Running the job twice on the same file creates no duplicate rows and does not re-check finished sites.
- Unit tests use a mock HTTP server (e.g. the JDK `HttpServer`) and cover:
  - https vs http and www vs bare domain;
  - a redirect chain, and too many redirects;
  - a non-HTML homepage;
  - robots.txt returning 404 or an HTML stub;
  - a timeout.
- An integration test (Testcontainers) loads a small file and processes it against the mock server.
- A test run on 1,000 real domains from the list finishes, and the share of successes is reported in the PR.
- `./gradlew build` passes.
