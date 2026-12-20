# Contributing

## Workflow

1. Create a short-lived branch from `main` (`feat/job-api`, `fix/lease-expiry`).
2. Keep pull requests small: one phase task or one fix at a time.
3. Use Conventional Commit messages: `feat: add job CRUD endpoints`, `fix: ...`, `test: ...`, `docs: ...`.
4. Write the test with the code. Every bug gets a failing test before the fix.
5. Run `mvn spotless:apply` and `mvn verify` before pushing.

## Code rules

- Controllers only handle requests and responses; business logic lives in services.
- Use clear names and keep methods short (about 20 lines), each doing one thing.
- Constructor injection only.
- Never call `Instant.now()` in business code; inject a `Clock` so time can be tested.
- Separate DTO classes for the API; never expose database entities.
- Config comes from environment variables; no secrets in the repo.

## Tests

- Name tests `method_condition_expectedResult`.
- Unit tests are `*Test` (run by `mvn test`). Integration tests are `*IT` (run by `mvn verify`).
- No `Thread.sleep` in tests; use Awaitility.

## Decisions

Record each major technical choice as a short file in `docs/adr/`.
