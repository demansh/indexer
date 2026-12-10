# Indexer

A Spring Boot monolith that discovers sites and indexes their pages. One artifact runs in one of several roles.
Design and requirements live in [`docs/`](docs), work items in [`tasks/`](tasks) (see [`AGENTS.md`](AGENTS.md)).

## Prerequisites

- JDK 25. Gradle runs on it and uses it as the toolchain for compiling and testing.
  With sdkman: `sdk use java 25.0.4-amzn` (or any installed Java 25).
- No local Gradle needed: use the wrapper `./gradlew` (Gradle 9.9.3).
- Docker with Compose v2: Postgres for local runs and Testcontainers for integration tests.

## Build

```bash
./gradlew build
```

Compiles the code, runs `spotlessCheck` and all tests, and builds the jar `build/libs/indexer.jar`.

The build fails on formatting violations. To fix the formatting of Java and Gradle Kotlin files:

```bash
./gradlew spotlessApply
```

## Test

```bash
./gradlew test
./gradlew test --tests 'com.dem.indexer.role.IndexerRoleTest'
```

Integration tests start their own Postgres (`postgres:18`) via Testcontainers; they need a running Docker daemon
but never use the compose DB.

Reports: `build/reports/tests/test/index.html`.

## Configuration

All settings live in `src/main/resources/application.yaml`; change them there and rebuild the jar. The DB is `indexer`
on port `5432`, user `indexer`. Only these values come from the environment:

| Variable       | Purpose                                                             | Default     |
|----------------|---------------------------------------------------------------------|-------------|
| `DB_PASSWORD`  | database password; kept in the git-ignored `.env`                   | required    |
| `DB_HOST`      | Postgres host; compose sets it to `db`                              | `localhost` |
| `INDEXER_ROLE` | application role; compose sets it per service (see [Roles](#roles)) | `api`       |
| `INDEXER_DISCOVERY_ENABLED` | run the discovery job; compose sets `true` in `discovery`     | `false`     |
| `INDEXER_DISCOVERY_INPUT_FILE` | site list; compose sets the mounted `file:/data/sample-1000.txt` | none |

Create `.env` from the template and set the password:

```bash
cp .env.example .env
```

Compose reads `.env` itself; for a run on the host export it with `set -a && source .env && set +a`.

Discovery settings, under `indexer.discovery`:

| Property | Purpose | Value |
|----------|---------|-------|
| `enabled` | run the discovery job on startup in the `discovery` role | `false` |
| `input-file` | site list, one domain per line; Spring resource location (`classpath:` or `file:`) | none |
| `load-batch-size` | rows per insert when loading the site list | `5000` |
| `user-agent` | `User-Agent` of discovery requests: a bot name with a contact URL | `indexer-bot/0.1 (+https://github.com/demansh/indexer)` |
| `connect-timeout` | TCP/TLS connect timeout | `5s` |
| `headers-timeout` | time from request to response headers | `10s` |
| `body-read-timeout` | deadline for reading a response body | `10s` |
| `fetch-batch-size` | pending rows fetched per query | `1000` |
| `concurrency` | sites checked at once | `200` |
| `progress-log-every` | log progress every N processed sites | `1000` |
| `shutdown-grace-period` | time for sites in flight to finish on shutdown | `20s` |
| `max-consecutive-db-errors` | failed saves in a row that stop the job | `10` |
| `recheck-after` | time until a successful site is discovered again | `30d` |
| `transient-retry-after` | retry delay after a transient failure | `1d` |
| `permanent-retry-after` | first retry delay after a permanent failure; doubles with every failure in a row | `7d` |
| `max-retry-after` | upper bound of the permanent retry delay | `90d` |
| `max-failures` | failures in a row that retire a site | `6` |
| `jitter` | random share added to or taken from every delay | `0.1` |
| `idle-poll-interval` | wait before the next pass when a pass finds no due site | `5m` |

## Run with Docker Compose

```bash
./gradlew bootJar && docker compose up --build
docker compose ps        # db and api become healthy
```

The `api` service runs the `api` role. The `discovery` service runs the `discovery` role from the same image; it
belongs to the compose profile `discovery` and starts only when the profile is enabled (see
[Run discovery in compose](#run-discovery-in-compose)).

The jar is built on the host and copied into the image; the app runs as a non-root user. Postgres data lives on the
named volume `db-data` and survives `docker compose down`; `docker compose down -v` deletes it. The DB port is
published only on `127.0.0.1`. After a change in `application.yaml`, rebuild the jar and the image with the command
above.

## Run locally

Start only the DB in compose and the app on the host:

```bash
docker compose up -d db
set -a && source .env && set +a
./gradlew bootRun
```

or from the built jar:

```bash
java -jar build/libs/indexer.jar
```

The app listens on port `8080`. Check it with:

```bash
curl localhost:8080/actuator/health            # {"status":"UP",...}
curl localhost:8080/actuator/health/liveness
curl localhost:8080/actuator/health/readiness
```

Only the `health` Actuator endpoint is exposed.

## Database migrations

Flyway applies the migrations from `src/main/resources/db/migration` on application startup, in every role;
applied versions are recorded in `flyway_schema_history`. Name new files `V<n>__<description>.sql` and never edit
a migration that has already been applied: change the schema with a new one.

## jOOQ code generation

jOOQ classes for the `public` schema (without `flyway_schema_history`) live in `src/generated/java`, package
`com.dem.indexer.db`. They are committed, so `./gradlew build` needs no database for codegen and Spotless ignores
them. jOOQ generates nothing for a schema without tables, so the directory may be absent. Codegen is not part of
the build; after changing a migration, regenerate manually:

```bash
docker compose up -d db
set -a && source .env && set +a
./gradlew bootRun          # applies the migrations; stop it once started
./gradlew jooqCodegen      # connects to 127.0.0.1:5432/indexer as indexer
git add src/generated
```

Codegen reads the password from `DB_PASSWORD`.

## Roles

The role is set by the property `indexer.role` or the environment variable `INDEXER_ROLE`.

| Role        | Purpose                          |
|-------------|----------------------------------|
| `api`       | HTTP API (default)               |
| `discovery` | site discovery (robots, sitemap) |
| `worker`    | page crawling and indexing       |

```bash
INDEXER_ROLE=worker ./gradlew bootRun
java -jar build/libs/indexer.jar --indexer.role=discovery
```

An unknown role fails startup with `Failed to bind properties under 'indexer.role'`.

## Admin API

Served only in the `api` role, without authentication: keep the port internal. It reads the shared DB, so a separate
`api` instance can watch the discovery job running in the `discovery` role.

`GET /admin/index-plan?page=<n>&size=<n>` returns the rows of `index_plan` ordered by `id` as JSON: `page` is
zero-based (default `0`), `size` defaults to `50`, max `500`. `next` is the URL of the next page with the same
`size`, or `null` on the last page. Invalid values give `400`; a page past the end gives an empty `items` list with
the real totals.

```bash
curl 'localhost:8080/admin/index-plan?page=0&size=2'
# {"page":0,"size":2,"totalItems":5,"totalPages":3,
#  "next":"http://localhost:8080/admin/index-plan?page=1&size=2","items":[{"id":1,"domain":"a.com",
#   "canonicalUrl":"https://www.a.com/","robotsTxtUrl":"https://www.a.com/robots.txt","discoveryStatus":"success",
#   "discoveryError":null,"lastDiscoveryAt":"2026-12-09T10:00:00Z","nextDiscoveryAt":"2027-01-08T10:00:00Z",
#   "discoveryFailures":0,"createdAt":"2026-12-09T09:00:00Z"},...]}
```

`discoveryStatus` is `success`, `failed` or `null` for a site never checked. `nextDiscoveryAt` is `null` for a site
never checked (due at once) and for a retired one; `discoveryFailures` counts failures in a row.

## Discovery job

In the `discovery` role with `indexer.discovery.enabled` the app loads `indexer.discovery.input-file` into
`index_plan` once after startup, then runs passes over the due sites on virtual threads and keeps running. A site is
due when it has never been checked or its `next_discovery_at` has passed; a pass takes the sites due at its start,
those never checked first, then the most overdue. When a pass finds nothing, the job waits `idle-poll-interval`.
After downtime the first passes catch up with every overdue site. Run a single instance: two would check the same
rows. Rows interrupted on shutdown or not saved stay due for the next pass.

Every result sets the next discovery time, with a random jitter of `jitter`:

- `success`: after `recheck-after`; the failure counter is reset.
- transient failure (`timeout`, `connect`, `http_429`, `http_5xx`, the same with the `robots_` prefix, `internal`):
  after `transient-retry-after`.
- any other failure: after `permanent-retry-after × 2^(failures − 1)`, at most `max-retry-after`.
- after `max-failures` failures in a row the site is retired: it stays `failed` with no next time.

A failed re-check of a `success` site keeps its `canonical_url` and `robots_txt_url`. An early re-check
(`IndexPlanRepository.requestEarlyRecheck`) makes a scheduled site due at once; it does not revive a retired one.

On the host:

```bash
set -a && source .env && set +a
INDEXER_ROLE=discovery INDEXER_DISCOVERY_ENABLED=true INDEXER_DISCOVERY_INPUT_FILE=file:data/sample-1000.txt \
  java -jar build/libs/indexer.jar
```

### Run discovery in compose

The discovery job runs in the `discovery` service, next to `api`: the admin API shows its progress while it runs.
`discovery` belongs to the compose profile `discovery`, so a plain `docker compose up` starts only `db` and `api`.
`discovery` enables the job and reads `file:/data/sample-1000.txt`: the git-ignored host directory `./data` is
mounted there read-only. Never scale `discovery` beyond one instance.

Prepare a site list:

```bash
./scripts/filter-small-sites.sh                                  # docs/small-sites.txt
./scripts/sample-sites.sh docs/small-sites.txt data/sample-1000.txt  # SAMPLE_SIZE, SAMPLE_SEED: 1000, 17
```

Discovery loads the list on top of existing rows and re-checks them on schedule. For a run that covers exactly
the list, empty the table first:

```bash
docker compose up -d db
docker compose exec db psql -U indexer -d indexer -c 'truncate index_plan restart identity'
```

Start it and watch progress:

```bash
./gradlew bootJar && docker compose --profile discovery up --build -d
docker compose logs -f discovery
curl 'localhost:8080/admin/index-plan?page=0&size=50'
```

The totals of every pass are logged; the job keeps waiting for due sites. Report on the table:

```bash
docker compose exec -T db psql -U indexer -d indexer < scripts/discovery-report.sql
```

Stop it with `docker compose --profile discovery stop discovery`.
