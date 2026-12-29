# RallyBoro contributor guidance

RallyBoro is a self-hostable volunteer signup and event staffing app. Keep the default build usable without a particular host, external identity provider or mail service.

## Development

- Follow the [Google Java Style Guide](https://google.github.io/styleguide/javaguide.html) with a 120-column limit. Use braces even for single-statement conditionals and loops. Run `./mvnw spotless:apply` to format Java and `./mvnw validate` to check Spotless and Checkstyle before running tests.
- Use Java 25, Docker and the Maven Wrapper. Run `./mvnw --batch-mode --no-transfer-progress clean verify` for the full build and integration tests. Maven installs the pinned frontend tools.
- In `frontend/`, use Node 24 and run `npm run format` for Prettier and `npm run check` for code generation, formatting, type-aware Oxlint and strict TypeScript checks. Keep generated files out of formatting changes.
- For UI changes, check mobile and desktop layouts. Run `scripts/test-ui.sh` for browser workflows and layout checks. See [setup and testing](docs/running.md) for prerequisites.
- Use isolated apps, disposable PostgreSQL databases and synthetic test data. Keep credentials, private links and personal data out of commits and logs.

## Java readability

- Use enums for closed sets of domain values such as error codes, audit actions and lifecycle states. Preserve public codes and persist enum names explicitly with `EnumType.STRING`. Use named constants for fixed values whose meaning or units would otherwise be unclear.
- Use descriptive names such as `criteriaBuilder` and `longitudeDeltaRadians`. Short loop indexes are fine. Precompile reusable regular expressions as `static final Pattern` fields and create a fresh matcher for each value.
- Share validation and authorization checks when their semantics match. Keep permission checks on both sides of locking when a concurrent change could affect access.

## Application boundaries

- Define business operations in [the GraphQL schema](src/main/resources/graphql/schema.graphqls). Use generated operation types in React/TypeScript. Edit the schema and operations, then regenerate through the build. See [API conventions](docs/api.md).
- Enforce permissions on the server for browser, guest and agent requests. Keep organization membership, event access and management grants distinct. Never link identities by matching names or email addresses.
- Keep contact details private by default. Preserve explicit sharing permissions and exclude participant details from public discovery. Test denied access alongside successful requests.
- Use typed Spring Data JPA repositories and generated-metamodel Criteria queries. Avoid handwritten SQL and textual JPQL/HQL in application code. Flyway owns PostgreSQL schema changes. Hibernate validates mappings with Open Session in View disabled.
- Preserve transaction boundaries, lock ordering, refresh after pessimistic locking and explicit event revisions. Cover capacity, overlap and retry behavior when changing signup logic. See [persistence decisions](docs/decisions/005-jpa-persistence.md).
