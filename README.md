# TitleRate (Java)

[![CI](https://github.com/coreystevensdev/titlerate-java/actions/workflows/ci.yml/badge.svg)](https://github.com/coreystevensdev/titlerate-java/actions/workflows/ci.yml)
![68 tests](https://img.shields.io/badge/tests-68-brightgreen)

Shows how title insurance is priced in Pennsylvania and New Jersey, using example rates and every step of the math.

**[Try the live demo](https://titlerate.coreystevens.dev/)**

Built with Java, Spring Boot, PostgreSQL, Docker and AWS EC2.

![TitleRate's estimate for a $350,000 owner policy in Pennsylvania. The price is $1,100.00, and two rows below it show how: $350 on the first $100,000 and $750 on the remaining $250,000.](docs/demo.png)

> [!NOTE]
> The rates are examples and haven't been checked against the ones filed with either state, so a result is not a quote.

## Problem

Title insurance protects a buyer or a lender if someone else turns out to have a claim on the property. Its price isn't one flat rate. Each slice of the property's value has its own rate, much like tax brackets, so a single total is hard to check.

## Solution

TitleRate prices each slice at its own rate, adds the slices up and shows every step. In the picture, the first $100,000 costs $350 and the other $250,000 costs $750, which makes $1,100. A lender's policy costs less when it is bought together with the owner's.

## Architecture

```mermaid
---
config:
  flowchart:
    wrappingWidth: 280
---
flowchart TB
    A["State, policy type and amount"] --> B["Look up the rates for that state"]
    B --> C["Price each slice at its own rate,<br/>then add them up"]
    C --> D["Take off the discount if there is one"]
    D --> E["Total, plus every step"]
```

Amounts are exact decimals, and each slice is rounded to the cent before they are added. That way the steps shown always match the total.

## Tech stack

| Layer | Technology | Why |
| --- | --- | --- |
| Service | Java and Spring Boot 4.2 | Security, database access and health checks come from one well-documented framework |
| Rates | PostgreSQL and Flyway | Rates are data, not code. Every change to them is a numbered script that can be reviewed |
| Sign-in | Spring Security, JWT, BCrypt | There are no sessions to store, and passwords are kept only as slow, salted hashes |
| Tests | JUnit 6 and Testcontainers | Runs against real PostgreSQL, so the database scripts have to run cleanly |
| Hosting | AWS EC2 and Caddy | Shares one small server with five other demos, so Java's memory is capped |
| Deploys | GitHub Actions with OIDC | Each deploy gets short-lived AWS access, so no AWS keys are stored in GitHub |

## Getting started

```bash
git clone https://github.com/coreystevensdev/titlerate-java.git
cd titlerate-java
docker compose up --build   # then open http://localhost:8081
```

Or ask the live service for the same price from a terminal:

```bash
curl -X POST https://titlerate.coreystevens.dev/api/calculate \
  -H 'Content-Type: application/json' \
  -d '{"state":"PA","policyType":"OWNER","amount":350000,"simultaneousIssue":false}'
```

| Route | What it does |
| --- | --- |
| `POST /api/calculate` | Prices a policy, open to anyone |
| `POST /api/auth/register`, `POST /api/auth/login` | Creates an account or signs in, and returns a token |
| `GET /api/auth/me` | Returns the signed-in user's own profile |

## Testing

68 tests, run with `./mvnw verify` while Docker is running. CI requires at least 97% line coverage and 100% branch coverage. That shows the code was exercised, not that the rates are right.

## Known limitations

- Every rate is dated January 1, 2024. The date is stored but not used when a rate is looked up.
- Changing a rate takes a database script and a deploy. There is no screen or route for it.
- Sign-in limits are counted inside one process and by network address, so people in one office share a limit.
- No test checks the rates the app ships with. The database tests load their own, for Pennsylvania only.

[The full list](README-engineering-reference.md#known-limitations) also covers token keys and database checks.

## Documentation

- [Engineering reference](README-engineering-reference.md): the calculation, routes, sign-in and running the app outside Docker

## License

[MIT](LICENSE)
