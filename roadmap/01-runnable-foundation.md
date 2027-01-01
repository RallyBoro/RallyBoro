---
title: "Phase 1 \u2014 Runnable foundation"
---

# Phase 1 — Runnable foundation

## Delivered foundation

The [initiative 1 verification record](../docs/initiative-1-verification.md) documents the original Tailscale HTTPS deployment, responsive shell, health checks, restart and restore with synthetic data. The [foundation decision](../docs/decisions/001-foundation.md) describes that prototype.

## Current application

- Java 25, Spring Boot and the Maven Wrapper build the application and package the React/TypeScript frontend. The [GraphQL API](../docs/api.md#deployment-discovery) publishes a schema, reference and discovery links.
- Operator-provided PostgreSQL stores application data. Flyway owns migrations and [Spring Data JPA with Hibernate](../docs/decisions/005-jpa-persistence.md) validates mappings.
- The [running guide](../docs/running.md) covers the non-root application container, configuration, secrets, HTTPS, diagnostics, backup and restore. Hosts can run without Tailscale, an external identity provider or mail.
- [CI](../docs/running.md#ci) reports Java, UI and email results independently. The runtime image requires all three checks. Desktop, tablet and mobile workflows use separate synthetic organizations.

## Original verification criteria

- A fresh checkout builds with `./mvnw clean verify` and starts using documented commands.
- The container starts successfully; health and UI checks work from mobile and desktop over the intended access path.
- Restart preserves synthetic data, migrations apply reproducibly, and a backup can be restored.
- No production credentials are committed or included in logs/images. Development fixtures are unavailable in the deployed configuration.

## Implementation issues

[Initiative #1](https://github.com/RallyBoro/RallyBoro/issues/1) established the foundation for the [staffing pilot](02-first-staffing-workflow.md).

- [#3: docs: decide prototype persistence, frontend, identity, and hosting](https://github.com/RallyBoro/RallyBoro/issues/3)
- [#4: feat: add runnable Spring Boot application and responsive shell](https://github.com/RallyBoro/RallyBoro/issues/4)
- [#5: feat: add persistent storage and versioned migrations](https://github.com/RallyBoro/RallyBoro/issues/5)
- [#6: build: package and deploy the prototype through Tailscale](https://github.com/RallyBoro/RallyBoro/issues/6)
- [#7: ci: verify application builds and document recovery](https://github.com/RallyBoro/RallyBoro/issues/7)
- [#8: docs: verify runnable foundation and establish API conventions](https://github.com/RallyBoro/RallyBoro/issues/8)
