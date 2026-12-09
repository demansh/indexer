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
| `INDEXER_CLEARANCE_INPUT_FILE` | site list for the index plan, one domain per line; Spring resource location (`classpath:` or `file:`) | `classpath:top-1m.txt` |
| `INDEXER_CLEARANCE_LOAD_BATCH_SIZE` | rows per insert when loading the site list | `5000` |
| `INDEXER_CLEARANCE_USER_AGENT` | `User-Agent` of clearance requests; required in the `discovery` role | required |
| `INDEXER_CLEARANCE_CONNECT_TIMEOUT` | TCP/TLS connect timeout of clearance requests | `5s` |
| `INDEXER_CLEARANCE_HEADERS_TIMEOUT` | time from request to response headers | `10s` |
| `INDEXER_CLEARANCE_BODY_READ_TIMEOUT` | deadline for reading a response body | `10s` |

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
