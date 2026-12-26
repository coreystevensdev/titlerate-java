# TitleRate (Java)

![CI](https://github.com/coreystevensdev/titlerate-java/actions/workflows/ci.yml/badge.svg)
![68 tests](https://img.shields.io/badge/tests-68-brightgreen)

TitleRate is a Java REST API for calculating illustrative Pennsylvania and New Jersey title insurance premiums. It uses Spring Boot, PostgreSQL and tiered rate schedules to calculate premiums, apply simultaneous-issue discounts and return an itemized breakdown.

[Live demo](https://titlerate.coreystevens.dev/)

## Try it

```bash
curl -X POST https://titlerate.coreystevens.dev/api/calculate \
  -H 'Content-Type: application/json' \
  -d '{"state":"PA","policyType":"OWNER","amount":350000,"simultaneousIssue":false}'
```

Expected demo result: `netPremium` 1100.00 ($350 for the first $100,000 and $750 for the next $250,000). The example uses the [illustrative seed schedule](src/main/resources/db/migration/V2__seed_rate_schedules.sql), not a verified insurance quote.

## Features

- Tiered calculations for owner and lender policies using `BigDecimal` and per-tier cent rounding.
- Itemized premium breakdown and simultaneous-issue discounts.
- Stateless JWT authentication, BCrypt password hashing and process-local authentication rate limits.
- Flyway database migrations and PostgreSQL integration tests.

![TitleRate estimating a $350,000 Pennsylvania owner policy: $1,100.00 net premium, with the two rate bands that produced it, $350 on the first $100,000 and $750 on the remaining $250,000](docs/demo.png)

## API endpoints

| Method | Path | Auth | What it does |
| --- | --- | --- | --- |
| `POST` | `/api/calculate` | none | Calculates a premium using the illustrative rate schedule. |
| `POST` | `/api/auth/register` | none | Creates an account and returns a JWT. |
| `POST` | `/api/auth/login` | none | Returns a JWT for an existing account. |
| `GET` | `/api/auth/me` | `ROLE_USER` | The caller's own profile, resolved from the token's subject claim. |
| `GET` | `/actuator/health` | none | Application health status. |
| `GET` | `/` | none | Browser calculator. |

Spring Security explicitly permits public routes and requires authentication for other requests.

## Architecture

```mermaid
flowchart TD
    A["POST /api/calculate\npublic, no auth required"] --> B[PremiumCalculationService]
    B --> C["RateScheduleRepository\nfindByStateAndPolicyTypeOrderByTierStart()"]
    C --> D["Walk tiers: amountInTier = min(remaining, tierCapacity)\ntierPremium = amountInTier / 1000 * ratePerThousand"]
    D --> E["basePremium = sum of tierPremiums\ndiscount = basePremium * simultaneousDiscountPct"]
    E --> F["PremiumResponse\n{basePremium, simultaneousDiscount, netPremium, breakdown}"]
```

Open-ended final tiers absorb the remaining amount. Each tier rounds to cents before summation; the response includes the breakdown and last reached tier's rate.

## Tech Stack

| Layer | Technology |
| --- | --- |
| Runtime | Java 21 compile target, Spring Boot 4.2, Java 25 container JRE |
| Authentication | Spring Security, JJWT, BCrypt |
| Persistence | Spring Data JPA, Hibernate, Flyway |
| Database | PostgreSQL 16 in tests; production reported as 18 |
| Testing | JUnit 5, MockMvc, Testcontainers, JaCoCo |
| Infrastructure | Docker, AWS EC2, Caddy, Terraform, GitHub Actions OIDC, SSM |

## Getting Started

```bash
cp .env.example .env      # set JWT_SECRET to a generated secret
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

Retrieve the authenticated user's profile using the JWT subject:

```bash
curl http://localhost:8080/api/auth/me -H "Authorization: Bearer <token>"
```

Or run the full stack with Docker Compose (API on port 8081):

```bash
cp .env.example .env
docker compose up
```

## Running Tests

```bash
./mvnw test
./mvnw verify
```

The [December 11, 2026 CI run](https://github.com/coreystevensdev/titlerate-java/actions/runs/48766684167) reported 68 tests and the following JaCoCo results across 20 classes. Docker is required for Testcontainers and the API smoke test.

| Metric | Measured | CI floor |
| --- | ---: | ---: |
| Line coverage | 97.02% (228/235) | 97% |
| Branch coverage | 100% (54/54) | 100% |

Coverage measures exercised code, not the accuracy of state rate schedules.

## Deployment

GitHub Actions uses OIDC and SSM to deploy to a shared AWS EC2 instance. Caddy terminates TLS.

## Known limitations

- PA and NJ seed rates are illustrative, dated 2024-01-01; they are not verified current filed rates. The calculation does not select rate versions by effective date.
- Schedule updates require a migration or seed update.
- Hibernate schema validation does not detect every column type change.
- Authentication rate limits are process-local; callers behind a shared NAT share a bucket.
- Current integration test fixtures seed PA rates only, and the test database uses a different PostgreSQL major version from production.
- Shared EC2 deployment; a blank JWT secret generates an ephemeral signing key that invalidates tokens on restart.

## Documentation

[Detailed engineering reference](README-engineering-reference.md)

## License

[MIT](LICENSE)
