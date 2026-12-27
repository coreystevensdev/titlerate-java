# Detailed engineering reference

![CI](https://github.com/coreystevensdev/titlerate-java/actions/workflows/ci.yml/badge.svg)
![68 tests](https://img.shields.io/badge/tests-68-brightgreen)

Illustrative title insurance premium calculator for PA and NJ. See the [main README](README.md) for the project overview. Spring Boot 4.2, Spring Security stateless JWT, Spring Data JPA, PostgreSQL. 68 tests (JUnit 6, MockMvc, a real embedded server for the responses an anonymous caller gets, and Testcontainers Postgres throughout). [Try it](https://titlerate.coreystevens.dev/): quote a premium in the browser, or `POST /api/calculate` with no token. Shares one EC2 instance with five other demos, deployed by GitHub Actions OIDC via SSM. Spin up locally with `docker compose up`.

## Engineering at a glance

- Spring Boot REST API for tiered title insurance premiums.
- JWT authentication, Flyway migrations and PostgreSQL.
- Testcontainers integration tests, JaCoCo coverage gates and Docker API smoke tests.
- AWS deployment via GitHub Actions OIDC and SSM.

## Try it

```bash
curl -X POST https://titlerate.coreystevens.dev/api/calculate \
  -H 'Content-Type: application/json' \
  -d '{"state":"PA","policyType":"OWNER","amount":350000,"simultaneousIssue":false}'
```

Expected demo result from the committed illustrative seed schedule: `netPremium` 1100.00 with the tier breakdown that produced it: the first
$100,000 at $3.50 per thousand, the remaining $250,000 at $3.00. `ratePerThousandApplied`
reports the tier the amount actually reached, not the top bracket in the schedule.

## Problem

A title insurance premium builds up across rate bands, so a total on its own cannot be checked by eye. This service returns the bands along with the total. The schedules are illustrative, and simultaneous-issue discounts are configured in the seed data. Actual premiums require verified current schedules and applicable rules; this service does not establish them.

## Solution

A REST API that walks the full tier list for a given state and policy type, accumulating premium across rate brackets. Each tier covers a property value band; only the amount within that band is rated at the tier's `ratePerThousand`. The final `basePremium` is the sum across all tiers (the same math as tax bracket accumulation). Simultaneous issue discount applies to the accumulated base. All amounts are `BigDecimal`, and each tier is rounded to the cent before summation, so the breakdown always adds up to `basePremium`.

## Features

![TitleRate estimating a $350,000 Pennsylvania owner policy: $1,100.00 net premium, with the two rate bands that produced it, $350 on the first $100,000 and $750 on the remaining $250,000](docs/demo.png)

A premium accrues across brackets the way income tax does, so the figure on its own does not explain itself and the page shows the bands underneath it. $350 of that estimate is the first $100,000 at $3.50 per thousand, and the other $750 is the remaining $250,000 at $3.00. "Reached the $3.00 per thousand band" is `ratePerThousandApplied`, which reports the tier the amount actually reached and not the last tier in the schedule.

| Method | Path | Auth | What it does |
| --- | --- | --- | --- |
| `POST` | `/api/calculate` | none | Calculates a premium from the stored illustrative schedule. This is what the page calls. |
| `POST` | `/api/auth/register` | none | Creates an account and returns a JWT. |
| `POST` | `/api/auth/login` | none | Returns a JWT for an existing account. |
| `GET` | `/api/auth/me` | `ROLE_USER` | The caller's own profile, resolved from the token's subject claim. |
| `GET` | `/actuator/health` | none | Application health status. What the deploy waits on before it considers the container up. |
| `GET` | `/` | none | The page above, served from `static/index.html`. |

Every public path is pinned one at a time in `SecurityConfig` rather than by opening a prefix, and `anyRequest().authenticated()` catches whatever is not on that list.

## Architecture

```mermaid
flowchart TD
    A["POST /api/calculate\npublic, no auth required"] --> B[PremiumCalculationService]
    B --> C["RateScheduleRepository\nfindByStateAndPolicyTypeOrderByTierStart()"]
    C --> D["Walk tiers: amountInTier = min(remaining, tierCapacity)\ntierPremium = amountInTier / 1000 * ratePerThousand"]
    D --> E["basePremium = sum of tierPremiums\ndiscount = basePremium * simultaneousDiscountPct"]
    E --> F["PremiumResponse\n{basePremium, simultaneousDiscount, netPremium, breakdown}"]
```

Open-ended final tiers (null `tierEnd`) absorb all remaining amount. The `breakdown` field in the response lists each tier's contribution for auditability.

## Tech Stack

| Layer | Technology | Why |
|---|---|---|
| Runtime | Spring Boot 4.2, Java 21 | Familiar enterprise Java stack. The tests and the shipped image both run on Java 25 over bytecode built for 21, so the runtime moves ahead of the language level rather than with it. The container runs as a plain user |
| Auth | Spring Security stateless + JJWT 0.13.0 | `OncePerRequestFilter` validates Bearer tokens; no session state |
| ORM | Spring Data JPA + Hibernate | Spring Data derived tier query. Flyway owns the schema; Hibernate runs `ddl-auto=validate` and refuses to boot if the entities drift from it |
| Passwords | BCrypt (Spring Security) | Industry-standard hashing with cost factor |
| Tests | JUnit 6, MockMvc, Testcontainers | Integration tests run against a real Postgres container, so the migrations are exercised in the dialect production uses; `@Sql(test-rates.sql)` narrows the seed per test class |
| DB | PostgreSQL, 16 in tests and 18 in production | H2 was dropped when Flyway took over the schema, since migrations written to satisfy both engines would never exercise either properly. Testcontainers and CI pin `postgres:16-alpine` while the deployed container is `postgres:18-alpine`, reporting 18.7, so the migrations are exercised in the right dialect but two majors behind the one serving traffic |
| Infrastructure | AWS EC2 t3.small, PostgreSQL 18 in a container, Caddy | Six demos share the box, nine containers in total, so the JVM is capped at 448m to leave room for its neighbours; it rested at 257m when last measured on 2026-11-20. Caddy terminates TLS per hostname, no ALB and no ACM |
| IaC | Terraform 1.9, GitHub Actions OIDC | Reproducible infra; CI deploys via short-lived IAM role, no stored AWS credentials |

## Getting Started

```bash
cp .env.example .env      # fill in JWT_SECRET
docker compose up -d db   # start PostgreSQL on :5434
./mvnw spring-boot:run    # starts on :8080
```

Calculate a PA lender policy for $150,000:

```bash
curl -X POST http://localhost:8080/api/calculate \
  -H "Content-Type: application/json" \
  -d '{"state":"PA","policyType":"LENDER","amount":150000,"simultaneousIssue":false}'
```

Register and get a JWT:

```bash
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"password123"}'
```

The exposed profile endpoint `GET /api/auth/me` requires the USER role and a valid JWT, which resolves the caller's own profile from the token's subject claim, never from a request parameter. `JwtFilter` reads the subject into the authentication principal and the controller looks the user up by it; the role claim never identifies anyone, it only becomes a granted authority so the `hasRole("USER")` gate can fire:

```bash
curl http://localhost:8080/api/auth/me -H "Authorization: Bearer <token>"
```

Or with Docker Compose (API on port 8081):

```bash
cp .env.example .env
docker compose up
```

## Running Tests

```bash
./mvnw test     # the 68 tests
./mvnw verify   # same, plus the jacoco coverage floors
```

Testcontainers starts a real `postgres:16-alpine`, so Docker has to be running.

JaCoCo gates coverage during `verify`. The December 1, 2026 baseline was 94.40% line and 77.78% branch coverage. The [December 11, 2026 CI run](https://github.com/coreystevensdev/titlerate-java/actions/runs/48766684167) reported 97.02% line (228/235) and 100% branch (54/54) coverage across 20 classes, with 68 tests. Current enforced floors in `pom.xml` are 97% line and 100% branch. The application entrypoint remains counted. Coverage is not a measure of rate-schedule accuracy or complete system behavior.

## Known Limitations

- Rate schedules are illustrative tiers for PA and NJ, dated 2024-01-01. The repository query selects by state and policy type, not effective date. Verify current schedules and applicable rules before production use.
- `ddl-auto=validate` is a structural check, not a type check. Measured: a renamed table or column fails the boot, but changing a column from `timestamp with time zone` to `timestamp` does not, so a type drifting from its entity will not be caught.
- No rate schedule update API; changes require a migration or seed update.
- The auth rate limiter keeps its windows in process. Two replicas therefore allow twice the configured ceiling, and a restart forgets every window. Moving it to Redis would fix both and add a runtime dependency this service does not currently have.
- The limiter keys on the remote address, so callers sharing one NAT or corporate gateway share a bucket. `server.forward-headers-strategy=NATIVE` means Tomcat rewrites that address from `X-Forwarded-For`, but only when the immediate peer is in its `internalProxies` set, so the trust boundary depends on the proxy configuration and network topology.
- No test checks the rates the app ships with. The integration fixture deletes the seeded rows and loads its own PA tiers, and the unit tests build their NJ rates by hand.
- A blank JWT secret generates an ephemeral signing key; tokens then stop working on restart. Configure a durable generated signing secret for deployments.

## License

[MIT](LICENSE)
