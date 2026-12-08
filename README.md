# Indexer

A Spring Boot monolith that discovers sites and indexes their pages. One artifact runs in one of several roles.
Design and requirements live in [`docs/`](docs), work items in [`tasks/`](tasks) (see [`AGENTS.md`](AGENTS.md)).

## Prerequisites

- JDK 25. Gradle runs on it and uses it as the toolchain for compiling and testing.
  With sdkman: `sdk use java 25.0.4-amzn` (or any installed Java 25).
- No local Gradle needed: use the wrapper `./gradlew` (Gradle 9.9.3).

## Build

```bash
./gradlew build
```

Compiles the code, runs `spotlessCheck` and all tests, and builds the jar `build/libs/indexer-0.0.1-SNAPSHOT.jar`.

The build fails on formatting violations. To fix the formatting of Java and Gradle Kotlin files:

```bash
./gradlew spotlessApply
```

## Test

```bash
./gradlew test
./gradlew test --tests 'com.dem.indexer.role.IndexerRoleTest'
```

Reports: `build/reports/tests/test/index.html`.

## Run locally

```bash
./gradlew bootRun
```

or from the built jar:

```bash
java -jar build/libs/indexer-0.0.1-SNAPSHOT.jar
```

The app listens on port `8080`. Check it with:

```bash
curl localhost:8080/actuator/health            # {"status":"UP",...}
curl localhost:8080/actuator/health/liveness
curl localhost:8080/actuator/health/readiness
```

Only the `health` Actuator endpoint is exposed.

## Roles

The role is set by the property `indexer.role` or the environment variable `INDEXER_ROLE`.

| Role        | Purpose                          |
|-------------|----------------------------------|
| `api`       | HTTP API (default)               |
| `discovery` | site discovery (robots, sitemap) |
| `worker`    | page crawling and indexing       |

```bash
INDEXER_ROLE=worker ./gradlew bootRun
java -jar build/libs/indexer-0.0.1-SNAPSHOT.jar --indexer.role=discovery
```

An unknown role fails startup with `Failed to bind properties under 'indexer.role'`.
