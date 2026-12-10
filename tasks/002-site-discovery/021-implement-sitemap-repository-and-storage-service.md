---
id: 21
title: Implement sitemap repository and storage service
status: todo
tags: [discovery]
created: 2026-12-10
---

# Scope
Data access and the service layer for `site_sitemap`: merge the sitemaps found for one site and read them back.
The discovery job (#27) calls it inside its transaction. Depends on #20.

# Decision
- A separate repository for `site_sitemap` instead of growing `IndexPlanRepository`.
- Saving merges the sitemaps of the site by `(index_plan_id, url)` instead of replacing them: a sitemap found
  again keeps its row (`id`, `created_at` and the per-sitemap state the Index Worker adds later, see
  `docs/design-worker.md`), only `source` and `kind` are updated; new sitemaps are inserted; sitemaps that were
  not found again are deleted. A repeated discovery with the same list changes nothing.
- The merge owns only the sitemaps found by discovery. When the Index Worker later stores child sitemaps of
  indexes in the same table, they are excluded from the merge and removed together with their parent.
- The service joins an outer transaction if there is one: the job saves the site result, robots.txt (#23) and
  sitemaps of one site atomically.

# Versions
- jOOQ classes from #20, Spring transactions from the existing setup; no new libraries

# Requirements
## Models (`com.dem.indexer.db.repo.model`)
- `SitemapSource` (`robots`, `html`, `guessed`) and `SitemapKind` (`urlset`, `sitemapindex`, `text`) enums with DB
  values, like `ClearanceStatus`.
- `FoundSitemap(url, source, kind)` and `StoredSitemap(id, url, source, kind, createdAt)`.

## Repository
- `SiteSitemapRepository` with `DefaultSiteSitemapRepository`:
  - batch upsert sitemaps of a site (`on conflict (index_plan_id, url) do update` of `source` and `kind` only);
  - delete the sitemaps of a site whose URL is not in the given list (an empty list deletes all);
  - fetch the sitemaps of a site ordered by `id`.

## Service (`com.dem.indexer.discovery.service`)
- `SitemapStorageService` with `DefaultSitemapStorageService`:
  - merge the sitemaps of one site in one transaction (joining an outer one);
  - fetch the sitemaps of one site.
- Duplicate URLs within one list are collapsed before saving, keeping the first source in priority order
  `robots`, `html`, `guessed`.

# Acceptance criteria
- Integration tests (Testcontainers):
  - merging two sitemaps into an empty site creates two rows;
  - merging a different list leaves only the new list;
  - a sitemap found again keeps its `id` and `created_at`, and its `source` and `kind` are updated;
  - merging the same list twice changes no row;
  - merging an empty list deletes all sitemaps of the site and no others;
  - a duplicate URL in one list is stored once with the higher-priority source;
  - a merge inside an outer transaction that rolls back leaves the previous sitemaps.
- `./gradlew build` passes.
