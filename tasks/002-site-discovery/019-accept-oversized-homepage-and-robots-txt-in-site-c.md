---
id: 19
title: Accept oversized homepage and robots.txt in site checker
status: done
tags: [discovery]
created: 2026-12-10
---

# Scope
Stop failing sites whose homepage or robots.txt is larger than the read limit. Found by the run in #17: 18 of
1,000 sites (3.9% of failed) got `too_large`, and a manual check showed working HTML sites with homepages of
1.8 MB, 1.9 MB and 19.5 MB. The homepage body is read but never used: HTML is decided by `Content-Type`.
Depends on #16.

# Versions
No new dependencies.

# Requirements
- Keep the limits (1 MiB homepage, 512 KiB robots.txt) as a cap on how much is read, not as a failure condition.
- When the limit is reached, stop reading, cancel the rest of the body and treat the body as read.
- The robots.txt HTML-signature check works on the bytes read up to the limit.
- A body that cannot be read (connection error, body read timeout) still fails as today.
- Remove `too_large` and `robots_too_large` from `FetchFailure` if nothing produces them any more.
- Update the requirement of #16 in its file ("A larger body is an error") to point to this task.

# Acceptance criteria
- A homepage larger than 1 MiB with `200` and an HTML `Content-Type` gives `success` (with a valid robots.txt).
- A robots.txt larger than 512 KiB that does not start like HTML is accepted.
- No more than the limit is buffered in memory for either body.
- Tests cover both oversized cases and the unreadable-body case.

# Decision
`LimitedBodySubscriber` keeps at most `maxBytes`: the chunk that crosses the limit is cut, the body completes
with the bytes read and the subscription is cancelled. `too_large` / `robots_too_large` are removed.
