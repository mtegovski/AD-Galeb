# AD Galeb booking API

Spring Boot backend for online tickets on intercity departures from Ohrid: orders, card payment
through Komercijalna banka, QR tickets by email, ticket scanning for drivers. The full spec and plan
are in [`../docs/online-booking.md`](../docs/online-booking.md).

Java 25 (compiles with any newer JDK), Spring Boot 4.2, MySQL 8.4, Maven (through `./mvnw`).

## Build and test

```bash
./mvnw verify
```

Unit tests always run. Integration tests start a real MySQL with Testcontainers and are **skipped
when Docker isn't available**. Install Docker Desktop to run them.

## Run locally

With Docker, either:

```bash
./mvnw spring-boot:test-run           # MySQL from Testcontainers, dev profile
```

or with the services in `compose.yaml` (MySQL and Mailpit, inbox at http://localhost:8025):

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

The API listens on http://localhost:8080 (health: `/actuator/health`). The dev profile uses the
**fake payment gateway** and allows the website from `http://localhost:3000` (`node serve-locales.mjs`)
and `http://localhost:4200` (`ng serve`).

## Timetable and prices

The backend reads `src/main/resources/timetable.json`, exported from the website's
`src/app/data/trip-selector.data.ts`. Never edit the JSON by hand. After changing prices or the
timetable, from the repository root:

```bash
npm run export-timetable            # rewrite the JSON
npm run export-timetable -- --check # fails if the JSON is out of date
```

Then release both the website and the backend. The application refuses to start if the timetable
is inconsistent (a departure on an unknown route, a fare against the direction of travel…), and
`TimetableTest` checks every Ohrid fare against the spec.

## Configuration

Production settings are in `src/main/resources/application.yml`, with secrets and server-specific
values from environment variables; `../deploy/env.example` lists them.
