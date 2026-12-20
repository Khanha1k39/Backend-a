# Rules for every sub-agent (READ FIRST)

Project root: `D:\cinema-booking`. Read `docs/SPEC.md` fully before coding — it is the contract
(ports, env vars, APIs, events, Redis keys, DB tables). Also read the existing code in `common-lib`
(auto-configs: `OutboxWriter`, `InboxAutoConfiguration.InboxGuard`, `EventJson`, `Events.*` payload records,
`Topics`, `CurrentUser`, `ApiException`, `ResourceServerAutoConfiguration` with `app.security.public-paths`)
and `grpc-api/src/main/proto/showtime.proto`. Reuse them, do not duplicate them.

## Ownership (parallel agents work in the same folder!)
- Only create/modify files inside the folders you OWN (listed in your task).
- NEVER edit: root `pom.xml`, `common-lib/**`, `grpc-api/**`, `docs/SPEC.md`, `docker-compose.yml`, `Dockerfile`
  — those belong to the coordinator. If you need a change there (bug, missing dependency in dependencyManagement,
  missing event field...), work around it locally if reasonable, and REPORT the requested change in your final message.
- Your module already has a skeleton `pom.xml`; replace it fully (keep parent `com.cinema:cinema-booking:0.1.0-SNAPSHOT`).

## Building / testing (no local JDK/Maven — everything via Docker)
- Docker Desktop may not be running yet (the user is starting it). Check with `docker info`. If it is not
  available, write all the code first, then re-check every few minutes (use the schedule tool, not shell sleep loops)
  for up to ~30 minutes; if still unavailable, finish with the code written and say clearly it was NOT compiled.
- Build with the isolated script (copies the repo into the container, safe for parallel use):
  `powershell -File D:\cinema-booking\scripts\mvn-docker.ps1 -Modules <your-module(s)> -Goals "verify" -Volume cinema-m2-<yourname>`
  Use your own `-Volume` name (given in your task) to avoid corrupting a shared Maven repo.
  First build downloads dependencies (slow) — use WaitMsBeforeAsync=10000 and a NotificationTimeoutSeconds.
- Goal: `verify` passes (unit tests + Testcontainers ITs). If Testcontainers cannot reach Docker from inside the
  container, at least make `package` compile and unit tests pass, and report it.
- Do NOT run `docker compose` for the whole stack (the coordinator does end-to-end runs). Do not stop/remove
  containers you did not start.

## Code quality bar (this is a portfolio project for a 2-years Spring Boot backend role)
- Java 21, Spring Boot 3.4.1, Spring Cloud 2024.0.0. Package layout `api / application / domain / infrastructure / config`.
- Clean, idiomatic, production-like code; short Javadoc on non-obvious classes explaining the *why*
  (e.g. why Lua script, why outbox). No TODO stubs for features listed in your task.
- `application.yml` uses the env vars from SPEC §2 with localhost defaults; add `spring.application.name`,
  actuator/prometheus, tracing (OTLP), structured logging (`logging.structured.format.console: ecs`), virtual threads,
  springdoc. Add an `application-test.yml` if useful.
- Flyway migrations, `ddl-auto: validate`. Tests: meaningful unit tests (Mockito) + at least one Testcontainers IT
  per service covering the main flow.
- Dependencies for observability in every service: `spring-boot-starter-actuator`, `micrometer-registry-prometheus`,
  `micrometer-tracing-bridge-otel`, `opentelemetry-exporter-otlp`.

## Final message to the coordinator
Return: files created (tree summary), what was verified (exact command + result), known issues,
and any change requests for coordinator-owned files.
