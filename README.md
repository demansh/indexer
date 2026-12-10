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
| `INDEXER_CLEARANCE_ENABLED` | run the clearance job; compose sets `true` in `discovery`     | `false`     |
| `INDEXER_CLEARANCE_INPUT_FILE` | site list; compose sets the mounted `file:/data/sample-1000.txt` | none |

Create `.env` from the template and set the password:

```bash
cp .env.example .env
```

Compose reads `.env` itself; for a run on the host export it with `set -a && source .env && set +a`.

Clearance settings, under `indexer.clearance`:

| Property | Purpose | Value |
|----------|---------|-------|
| `enabled` | run the clearance job on startup in the `discovery` role | `false` |
| `input-file` | site list, one domain per line; Spring resource location (`classpath:` or `file:`) | none |
| `load-batch-size` | rows per insert when loading the site list | `5000` |
| `user-agent` | `User-Agent` of clearance requests: a bot name with a contact URL | `indexer-bot/0.1 (+https://github.com/demansh/indexer)` |
| `connect-timeout` | TCP/TLS connect timeout | `5s` |
| `headers-timeout` | time from request to response headers | `10s` |
| `body-read-timeout` | deadline for reading a response body | `10s` |
| `fetch-batch-size` | pending rows fetched per query | `1000` |
| `concurrency` | sites checked at once | `200` |
| `progress-log-every` | log progress every N processed sites | `1000` |
| `shutdown-grace-period` | time for sites in flight to finish on shutdown | `20s` |
| `max-consecutive-db-errors` | failed saves in a row that stop the job | `10` |

## Run with Docker Compose

```bash
./gradlew bootJar && docker compose up --build
docker compose ps        # db and api become healthy
```

The `api` service runs the `api` role. The `discovery` service runs the `discovery` role from the same image; it
belongs to the compose profile `discovery` and starts only when the profile is enabled (see
[Run clearance in compose](#run-clearance-in-compose)).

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
`api` instance can watch the clearance job running in the `discovery` role.

`GET /admin/index-plan?page=<n>&size=<n>` returns the rows of `index_plan` ordered by `id` as JSON: `page` is
zero-based (default `0`), `size` defaults to `50`, max `500`. `next` is the URL of the next page with the same
`size`, or `null` on the last page. Invalid values give `400`; a page past the end gives an empty `items` list with
the real totals.

```bash
curl 'localhost:8080/admin/index-plan?page=0&size=2'
# {"page":0,"size":2,"totalItems":5,"totalPages":3,
#  "next":"http://localhost:8080/admin/index-plan?page=1&size=2","items":[{"id":1,"domain":"a.com",
#   "canonicalUrl":"https://www.a.com/","robotsTxtUrl":"https://www.a.com/robots.txt","clearanceStatus":"success",
#   "clearanceError":null,"lastClearanceAt":"2026-12-09T10:00:00Z","createdAt":"2026-12-09T09:00:00Z"},...]}
```

`clearanceStatus` is `success`, `failed` or `null` for a pending site.

## Clearance job

In the `discovery` role with `indexer.clearance.enabled` the app loads `indexer.clearance.input-file` into
`index_plan` after startup and checks every pending site (`clearance_status is null`) on virtual threads. The
process keeps running when the job finishes; the totals are in the log. Run a single instance: two would check the
same rows. The job can be restarted at any time: finished rows are never re-checked, and rows interrupted on
shutdown or not saved stay pending for the next run.

On the host:

```bash
set -a && source .env && set +a
INDEXER_ROLE=discovery INDEXER_CLEARANCE_ENABLED=true INDEXER_CLEARANCE_INPUT_FILE=file:data/sample-1000.txt \
  java -jar build/libs/indexer.jar
```

### Run clearance in compose

The clearance job runs in the `discovery` service, next to `api`: the admin API shows its progress while it runs.
`discovery` belongs to the compose profile `discovery`, so a plain `docker compose up` starts only `db` and `api`.
`discovery` enables the job and reads `file:/data/sample-1000.txt`: the git-ignored host directory `./data` is
mounted there read-only. Never scale `discovery` beyond one instance.

Prepare a site list:

```bash
./scripts/filter-small-sites.sh                                  # docs/small-sites.txt
./scripts/sample-sites.sh docs/small-sites.txt data/sample-1000.txt  # SAMPLE_SIZE, SAMPLE_SEED: 1000, 17
```

Clearance never re-checks finished rows and loads the list on top of existing ones. For a run that covers exactly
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

The totals are logged when the job finishes; the `discovery` process keeps running. Report on the table:

```bash
docker compose exec -T db psql -U indexer -d indexer < scripts/clearance-report.sql
```

Stop it with `docker compose --profile discovery stop discovery`.
