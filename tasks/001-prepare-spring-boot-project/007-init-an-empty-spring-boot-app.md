---
id: 7
title: Init an empty Spring Boot app
status: done
tags: [prepare]
created: 2026-12-08
---

# Scope
Initialize an empty Spring Boot application in the repository root.

# Versions
- Java 25 (LTS), configured via Gradle toolchain
- Spring Boot 4.2.0
- Gradle 9.9.3 via the Gradle wrapper, Kotlin DSL (`build.gradle.kts`, `settings.gradle.kts`)
- Spotless Gradle plugin 8.12.0 with palantir-java-format 2.103.0 (4-space indent, 120-char lines)
- Library versions (Actuator, test dependencies) come from the Spring Boot BOM, not pinned manually

# Requirements
- Single Gradle module, base package `com.dem.indexer`.
- Monolith with roles: one artifact, the role is selected by property `indexer.role` (env `INDEXER_ROLE`).
  - Allowed values: `api`, `discovery`, `worker`; default `api`.
  - Role-specific beans are activated with `@ConditionalOnProperty`; an unknown role fails startup.
  - In this task the roles have no beans yet; only the selection mechanism and validation.
- Spring Boot Actuator instead of a hello-world endpoint:
  - expose only `health`; enable liveness and readiness probes.
- Spotless: `spotlessApply` formats Java and Gradle Kotlin files, `spotlessCheck` is part of `./gradlew check`.
- JVM virtual threads enabled (`spring.threads.virtual.enabled=true`).

# Acceptance criteria
- `./gradlew build` passes, including `spotlessCheck`.
- `./gradlew bootRun` starts the app; `GET /actuator/health` returns `UP`.
- Starting with `INDEXER_ROLE=unknown` fails with a clear error message.
- A test covers role validation (valid role starts, unknown role fails).
