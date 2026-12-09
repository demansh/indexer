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

Local values live in `.env` (git-ignored). Create it from the template and fill in the values:

```bash
cp .env.example .env
```

| Variable       | Purpose                                         | Default     |
|----------------|-------------------------------------------------|-------------|
| `DB_HOST`      | Postgres host (set to `db` inside compose)      | `localhost` |
| `DB_PORT`      | Postgres port; compose publishes it on 127.0.0.1 | `5432`      |
| `DB_NAME`      | database name                                   | `indexer`   |
| `DB_USER`      | database user                                   | `indexer`   |
| `DB_PASSWORD`  | database password                               | required    |
| `APP_PORT`     | host port published for the app in compose      | `8080`      |
| `INDEXER_ROLE` | application role                                | `api`       |
| `INDEXER_CLEARANCE_ENABLED` | run the clearance job on startup in the `discovery` role | `false` |
| `INDEXER_CLEARANCE_INPUT_FILE` | site list for the index plan, one domain per line; Spring resource location (`classpath:` or `file:`); required when clearance is enabled | none |
| `INDEXER_CLEARANCE_LOAD_BATCH_SIZE` | rows per insert when loading the site list | `5000` |
| `INDEXER_CLEARANCE_USER_AGENT` | `User-Agent` of clearance requests; required in the `discovery` role | required |
| `INDEXER_CLEARANCE_CONNECT_TIMEOUT` | TCP/TLS connect timeout of clearance requests | `5s` |
| `INDEXER_CLEARANCE_HEADERS_TIMEOUT` | time from request to response headers | `10s` |
| `INDEXER_CLEARANCE_BODY_READ_TIMEOUT` | deadline for reading a response body | `10s` |
| `INDEXER_CLEARANCE_FETCH_BATCH_SIZE` | pending rows fetched per query by the clearance job | `1000` |
| `INDEXER_CLEARANCE_CONCURRENCY` | sites checked at once | `200` |
| `INDEXER_CLEARANCE_PROGRESS_LOG_EVERY` | log progress every N processed sites | `1000` |
| `INDEXER_CLEARANCE_SHUTDOWN_GRACE_PERIOD` | time for sites in flight to finish on shutdown | `20s` |
| `INDEXER_CLEARANCE_MAX_CONSECUTIVE_DB_ERRORS` | failed saves in a row that stop the job | `10` |

## Run with Docker Compose

```bash
./gradlew bootJar && docker compose up --build
docker compose ps        # both db and app become healthy
```

The jar is built on the host and copied into the image; the app runs as a non-root user. Postgres data lives on the
named volume `db-data` and survives `docker compose down`; `docker compose down -v` deletes it. The DB port is
published only on `127.0.0.1`.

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
./gradlew jooqCodegen      # connects to 127.0.0.1:$DB_PORT/$DB_NAME as $DB_USER
git add src/generated
```

Codegen reads `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` from the environment (defaults as in the table above).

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

In the `discovery` role with `INDEXER_CLEARANCE_ENABLED=true` the app loads `INDEXER_CLEARANCE_INPUT_FILE` into
`index_plan` after startup and checks every pending site (`clearance_status is null`) on virtual threads. The
process keeps running when the job finishes; the totals are in the log. Run a single instance: two would check the
same rows. The job can be restarted at any time: finished rows are never re-checked, and rows interrupted on
shutdown or not saved stay pending for the next run.

```bash
INDEXER_ROLE=discovery INDEXER_CLEARANCE_ENABLED=true INDEXER_CLEARANCE_USER_AGENT='indexer/1.0 (+https://...)' \
  INDEXER_CLEARANCE_INPUT_FILE=classpath:top-1m.txt java -jar build/libs/indexer.jar
```
