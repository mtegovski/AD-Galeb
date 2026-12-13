# Online ticket booking for departures from Ohrid

Specification and implementation plan for selling tickets directly on galeb.mk, with card payment
through Komercijalna banka and a confirmation email that carries a QR-code ticket.

| | |
|---|---|
| Status | Draft, not started |
| Last updated | 2026-12-06 |
| Scope | Intercity departures that start in Ohrid (`OHR`) |
| Bank | Komercijalna banka AD Skopje (gateway: cPay or NestPay, to be confirmed) |
| Website | Stays on cPanel (static Angular, Apache), unchanged hosting |
| Backend | **Spring Boot 4.2** (Java 25 LTS) on a **separate VPS** at `https://api.galeb.mk`, MySQL 8.4 LTS |

---

## Contents

1. [Summary](#1-summary)
2. [The project today](#2-the-project-today)
3. [Scope](#3-scope)
4. [Ticket types and pricing rules](#4-ticket-types-and-pricing-rules)
5. [Seat quota](#5-seat-quota)
6. [Architecture](#6-architecture)
7. [Payment gateway](#7-payment-gateway)
8. [Purchase flow and order statuses](#8-purchase-flow-and-order-statuses)
9. [Database](#9-database)
10. [API](#10-api)
11. [Tickets, QR codes and checking tickets](#11-tickets-qr-codes-and-checking-tickets)
12. [Email and PDF](#12-email-and-pdf)
13. [Frontend changes](#13-frontend-changes)
14. [Security](#14-security)
15. [VPS setup and deployment](#15-vps-setup-and-deployment)
16. [Configuration](#16-configuration)
17. [Testing](#17-testing)
18. [Operations](#18-operations)
19. [Legal and compliance](#19-legal-and-compliance)
20. [Implementation plan](#20-implementation-plan)
21. [Open questions](#21-open-questions)
22. [Risks](#22-risks)
23. [References](#23-references)

---

## 1. Summary

The site used to link every "Book ticket" button to Obilet, the company's former online ticket
partner. This feature replaces it with the company's own checkout **for intercity departures from
Ohrid only**, and the site no longer links to Obilet at all (decided 2026-12-13):

- The customer picks a departure in the timetable, chooses a date and passengers, and pays by card
  on Komercijalna banka's payment page.
- Once the payment is confirmed on the server, the system issues one ticket per passenger, each
  with a signed QR code. It then emails them in the customer's language (mk/en/sr).
- The driver scans the QR codes with a phone. The company gets a passenger list for each
  departure.
- Every other trip, and the local Ohrid lines, are sold at the ticket office or on the bus: the
  timetable says so instead of showing a button. The header and home-page "Book ticket" buttons
  open the timetable from Ohrid.

The website stays a static Angular site on cPanel. The new piece is a **Spring Boot API on its own
small VPS** (`api.galeb.mk`), with a MySQL database. A VPS avoids the limits of shared hosting:
memory caps, processes being stopped, cron intervals and shared mail servers. Those limits matter
for a payment system.

---

## 2. The project today

| Area | Current state | What it means for booking |
|---|---|---|
| Framework | Angular 22, standalone components, Tailwind 4, `@angular/localize` (mk is the source; en, sr) | The checkout follows the same patterns and i18n |
| Rendering | `outputMode: "static"`, all routes prerendered (`src/app/app.routes.server.ts`), served by Apache through `src/root/.htaccess` | No server code today; the backend is new and lives on the VPS |
| Timetable and prices | Hard-coded in `src/app/data/trip-selector.data.ts` (`ROUTES`, `RUNS`, `pricesByRoutes`, `CITY_TRANSLATIONS`); GTFS in `src/assets/gtfs/galeb-gtfs.zip` | The backend must use **the same data**: exported to `timetable.json` ([§6](#6-architecture)) |
| Trip logic | `buildTripOptions()` in `src/app/utils/trip-selector.util.ts` removes duplicate trips by arrival time | The backend checks the exact `runId` and destination directly and doesn't rely on that de-duplication |
| Booking links | `TicketService` (`src/app/services/ticket.service.ts`) built Obilet URLs for the timetable (`trip-selector.component.html`, cards and table), header and hero | Removed: Ohrid trips go to `/book`, the header and hero to `/trips?from=OHR`, other trips show "tickets at the counter or on the bus" |
| Calendar | No dates. The FAQ says all lines run daily; GTFS `calendar.txt` says `DAILY` until 2027-10-04 | The checkout needs a date picker |
| HTTP | No `provideHttpClient`, no environment files | Both need adding |
| Analytics | GA4 behind Consent Mode, `AnalyticsService.trackBooking()` | Add the GA4 `begin_checkout` and `purchase` events |
| Tests | Vitest | Frontend tests stay on Vitest; the backend uses JUnit 5 |

### Data problems to fix first

1. **The Ohrid stop on R1 holds Skopje coordinates.** `boardingLocations` of the `OHR` stop on R1
   are the Skopje drop-off points (Archbishop Cathedral, Gjorche Petrov), used on purpose by the
   "arrival stops" map (`mapModalTitle`). They must not appear on a ticket as the boarding point.
   Add a real **Ohrid boarding point** (bus station address and coordinates) to the data for the
   email and ticket.
2. **`SKPBIT` is a stand-in city** for "Skopje via Bitola" (R5, R9) with its own price
   (`OHR-SKPBIT`). Show it as "Skopje (via Bitola)" to customers, but keep the `SKPBIT` key for
   prices.
3. **`studentTicketMKD` is the price of a student *return* ticket.** There's no one-way student
   ticket. The field name doesn't say this; add a comment on `TicketPrice.studentTicketMKD` in
   `trip-selector.models.ts`. The timetable can also be relabelled "Student (return)" so customers
   aren't misled.

---

## 3. Scope

### In scope

A trip can be booked online when **both** are true:

- it's on the intercity timetable (`/trips`, `mode === 'intercity'`), and
- it starts in Ohrid (`fromCityId === 'OHR'`).

On every Ohrid route, Ohrid is the first stop (offset 0), so the departure time from Ohrid is the
run's `departureTimeLocal`.

| Route | Runs | Destinations from Ohrid |
|---|---|---|
| R1 (via Kičevo) | 05:30, 10:45, 15:00, 19:00 | KIC, SKP |
| R3 (to Belgrade via Kičevo) | 17:45 | KIC, GOS, TET, SKP, KUM, VRA, LES, NIS, JAG, BEG |
| R5 (to Belgrade via Bitola) | 15:30 | RES, BIT, PRI, KAV, VEL, SKPBIT (its price list has no Ohrid→Serbia fares) |
| R7 (to Kočani) | 06:00 | RES, BIT, PRI, VEL, STI, KOC |
| R9 (to Skopje via Bitola) | 10:00 | RES, BIT, PRI, VEL, SKPBIT |

That's **8 departures a day**. Obilet doesn't sell Štip and Kočani, so own booking covers them for
the first time.

### Out of scope

- Local Ohrid lines (`/trips/local`).
- Trips that don't start in Ohrid (sold at the ticket office or on the bus).
- Choosing a seat number.
- Monthly passes (no intercity monthly prices exist, see [§4](#4-ticket-types-and-pricing-rules)).
- Customers changing their own booking (version 1: through the office).

---

## 4. Ticket types and pricing rules

The **backend** computes all prices from the shared timetable data. The browser only displays
them.

### Passenger types × fare

| Ticket | Available when | Price |
|---|---|---|
| Adult one-way | Always | `oneWayTicketMKD` |
| Adult return | The fare has `returnTicketMKD` | `returnTicketMKD` |
| Student one-way | **Doesn't exist** | — |
| Student return | The fare has `studentTicketMKD` | `studentTicketMKD` |
| Child (4–10) one-way | International fare (the fare has `oneWayTicketRSD`) | 50% of `oneWayTicketMKD`, rounded per the agreed rule |
| Child (4–10) return | International fare and `returnTicketMKD` exists | 50% of `returnTicketMKD`, rounded |
| Monthly | Not offered: no intercity fare has `monthlyTicketMKD` | — |

**International** is decided from the data: a fare is international when it has an RSD price.
From Ohrid that's VRA, LES, NIS, JAG and BEG, all on R3 17:45.

### Ohrid fares (from `pricesByRoutes`)

| To | One-way | Return | Student (return) | Child one-way / return |
|---|---|---|---|---|
| RES | 310 | 500 | 310 | — |
| BIT | 420 | 670 | 420 | — |
| PRI | 630 | 1000 | 630 | — |
| KAV | 820 | 1300 | 820 | — |
| VEL | 950 | 1450 | 950 | — |
| STI | 1000 | 1600 | 1000 | — |
| KOC | 1100 | 1720 | 1100 | — |
| KIC | 420 | 550 | — | — |
| GOS | 500 | 790 | — | — |
| TET | 610 | 880 | — | — |
| SKP | 950 | 1350 | 950 | — |
| SKPBIT | 1050 | — | 1050 | — |
| KUM | 1100 | — | — | — |
| VRA, LES, NIS | 1800 | 3200 | — | 900 / 1600 |
| JAG, BEG | 2700 | 4700 | — | 1350 / 2350 |

Child prices are shown before any rounding rule.

Skopje via Bitola (`SKPBIT`) has a student return (1050) but no adult return. The student's way back
is valid on the via-Bitola runs to Ohrid (R6, R10), which sell `SKPBIT-OHR`.

### Rules

- **Currency:** the customer is always charged in MKD. RSD prices are shown for information only.
- **Return tickets are open returns.** The outbound leg has a fixed run and date. The return leg
  can be used on any run that sells the reverse fare (`<to>-OHR` in the route's `prices`), from the
  outbound date until `outbound date + RETURN_VALIDITY_DAYS`. This keeps the return on the same
  corridor automatically: a Skopje return bought via Kičevo is valid on R2 and R4 (`SKP-OHR`), not
  on the via-Bitola routes (`SKPBIT-OHR`).
- **Student tickets are always return tickets.** They get the same two coupons as any return
  ticket (outbound fixed, return open). The API rejects `type: "student"` with `fare: "one_way"`
  (`TYPE_NOT_AVAILABLE`), and the checkout sets the fare to "return" when a passenger is a
  student.
- **Student and child tickets** require proof (student ID, child's age) at boarding. The ticket
  and email say so.
- **Children under 4:** not sold online (policy to be confirmed).
- **Limit per order:** `max-tickets-per-order` (suggested 9). All passengers travel on the same
  departure, date and destination.
- **Sales window:** from today until `booking-window-days` ahead (suggested 60). Sales for a
  departure close `sales-cutoff` before it leaves (suggested 60 minutes), in Europe/Skopje time.
- **Service days:** daily, within the GTFS validity period. Keep a list of `closed-dates` for days
  without service (for example 1 January, if the company wants it).

---

## 5. Seat quota

The ticket counter, the driver and (while its contract runs) Obilet all sell the same seats, and there's no shared seat
system. The website therefore sells from a **fixed online quota** for each departure and date
(`default-quota`, for example 10, changeable per departure and date in the admin).

All online tickets board in Ohrid, at the first stop, so every outbound ticket uses one seat for
the whole run. **The quota is a simple count per run and date**; no per-segment seat maths is
needed.

Return coupons are open and **don't** use a quota seat.

Seats in use for a run and date are the outbound tickets of orders that are:
- `PAID` or `ISSUED`, or
- `NEEDS_REVIEW` **with a payment** (`paid_at` set). An order sent to review unpaid (the bank
  still said "pending" after 60 minutes) doesn't keep its seats; if its payment arrives later,
  it's handled like any late payment, or
- `PENDING` with `held_until > now` (seat holds expire on their own; no cleanup job is needed for
  correctness).

The count happens inside a `@Transactional` method that locks the `run_quota` row
(`SELECT … FOR UPDATE`), so two customers can't take the last seat at the same time.

---

## 6. Architecture

```
 cPanel (Apache)                               VPS (Ubuntu LTS)
 ┌──────────────────────────────┐              ┌──────────────────────────────────────────┐
 │ galeb.mk                     │              │ api.galeb.mk                             │
 │  public_html/ (static        │  fetch/JSON  │  Caddy :443 (automatic HTTPS)            │
 │  Angular, unchanged hosting) │ ───────────► │    └─► Spring Boot :8080 (systemd)       │
 │  incl. /book, /book/result,  │              │          │            │                  │
 │  /ticket shells              │              │      MySQL 8.4    @Scheduled jobs        │
 │                              │              │    (127.0.0.1)   (reconcile, emails,     │
 │  DNS zone: A api → VPS IP    │              │                   daily report)          │
 │  Mailbox tickets@galeb.mk ◄──┼── SMTP 465 ──┤                                          │
 └──────────────────────────────┘              └───────────────┬──────────────────────────┘
                                                               │ form POST via browser,
                                                               │ status API (server to server)
                                                               ▼
                                         Komercijalna banka hosted payment page (cPay / NestPay)
```

### Stack

| Concern | Choice |
|---|---|
| Runtime | Java 25 LTS (Eclipse Temurin), Spring Boot 4.2, Jackson 3, virtual threads on |
| Build | Maven (`./mvnw`), one executable JAR |
| Web | Spring Web MVC, Bean Validation, `@RestControllerAdvice` for error responses |
| Data | MySQL 8.4 LTS; plain SQL through `JdbcClient` repositories (the quota lock needs exact SQL anyway); Flyway migrations |
| Security | Spring Security: public API without sessions; form login, sessions and CSRF for `/staff/**` |
| Scheduling | `@Scheduled` with ShedLock (on MySQL), so jobs stay safe if a second instance ever runs |
| Templates | Thymeleaf for the emails and the staff pages; `MessageSource` with `messages_{mk,en,sr}.properties` |
| Email | Spring Mail (Jakarta Mail), `MimeMessageHelper.addInline` for QR images |
| QR | ZXing (`core`, `javase`) |
| PDF | OpenPDF, with an embedded Cyrillic-capable TTF (Open Sans or Noto Sans), since the built-in PDF fonts have no Cyrillic |
| Ticket signing | JDK built-in Ed25519 (`KeyPairGenerator.getInstance("Ed25519")`, `Signature`) |
| Rate limiting | Bucket4j (in memory; one instance) |
| Bot protection | Cloudflare Turnstile, checked on the server |
| HTTP client | Spring `RestClient` for the bank's status API and Turnstile |
| Time | One `Clock` bean (Europe/Skopje logic in one place, easy to test) |
| Observability | Spring Boot Actuator (`health` public, the rest local only), Logback to journald |
| Tests | JUnit 5, AssertJ, MockMvc, Testcontainers (MySQL) |

### One source of truth for timetable and prices

`src/app/data/trip-selector.data.ts` stays the only place anyone edits routes, runs and prices.
Java can't import TypeScript, so:

- `scripts/export-timetable.mjs` bundles the data file with esbuild, imports it, and writes
  `backend/src/main/resources/timetable.json` (cities with translations, routes with stops and
  prices, runs, the Ohrid boarding point).
- `npm run export-timetable` runs it. The JSON is **committed**, so the backend builds without
  Node. A check (`npm run export-timetable && git diff --exit-code`, locally or in CI) fails if
  someone changed prices but didn't export.
- The backend loads the file once at startup into immutable records (`Timetable`, `Route`, `Run`,
  `Fare`). A unit test checks the Ohrid fares against the table in [§4](#4-ticket-types-and-pricing-rules).
- **Release the website and the backend together** whenever prices or the timetable change.

```jsonc
// backend/src/main/resources/timetable.json (shape)
{
  "generatedFrom": "src/app/data/trip-selector.data.ts",
  "cities": { "OHR": { "mk": "Охрид", "en": "Ohrid", "sr": "Охрид" }, "...": {} },
  "ohridBoarding": { "lat": 0, "lng": 0, "label": { "mk": "…", "en": "…", "sr": "…" } },
  "routes": [
    {
      "id": "R1",
      "name": "OHR – SKP",
      "stops": [{ "cityId": "OHR", "arrivalOffsetMin": 0, "departureOffsetMin": 0 }],
      "prices": { "OHR-SKP": { "oneWayTicketMKD": 950, "returnTicketMKD": 1350, "studentTicketMKD": 950 } }
    }
  ],
  "runs": [{ "id": "R1-0530", "routeId": "R1", "departureTimeLocal": "05:30" }]
}
```

### Repository layout (new parts)

```
docs/online-booking.md                    this file
scripts/export-timetable.mjs              timetable.json for the backend
backend/
  pom.xml
  mvnw, .mvn/
  src/main/java/mk/galeb/booking/
    BookingApplication.java
    config/        BookingProperties (@ConfigurationProperties), SecurityConfig, CorsConfig,
                   ClockConfig, SchedulingConfig (ShedLock)
    timetable/     Timetable, TimetableLoader, Route, Stop, Run, Fare, CityNames
    booking/       Eligibility, Pricing, PassengerType, FareType, BookingOptionsController
    order/         Order, OrderPassenger, OrderStatus, OrderRepository, OrderService,
                   OrderController
    quota/         QuotaService
    payment/       PaymentGateway, CpayGateway, NestpayGateway, PaymentForm, GatewayResult,
                   PaymentController, PaymentEventRepository, ReconciliationJob
    ticket/        TicketIssuer, TicketRepository, TicketTokenSigner, TicketNumbers,
                   QrCodeRenderer, TicketPdfRenderer, TicketTexts, TicketController,
                   TicketMailer, EmailLog, TicketDeliveryJob, TicketResends
    order/         … OrderAdmin (refund, issue or close an order in review)
    ticket/        … TicketAdmin (office resend, void one ticket)
    staff/         StaffUser, StaffAccounts (accounts, sign-in), StaffAccountsCommand
                   (--create-admin …), LoginThrottle, StaffLoginFlow, StaffSessionCheck,
                   StaffExceptionHandler
      scan/        ScanService, ScanController, ScanPageController, StaffRuns, ManifestController
      admin/       AdminOrdersController, OrdersCsv, DeparturesController, DailyReport
    common/        ApiError, ApiExceptionHandler, RateLimitFilter, TurnstileVerifier, Masking
  src/main/resources/
    application.yml
    application-dev.yml
    db/migration/V1__init.sql, V2__…, V3__ticket_delivery.sql, V4__staff_credentials_version.sql,
    V5__departure_cancellation.sql, V6__offline_scans.sql, V7__self_cancellation.sql
    timetable.json
    fonts/OpenSans-Regular.ttf, OpenSans-Bold.ttf, OFL.txt (the fonts' licence)
    messages.properties (English, also the fallback), messages_mk.properties, messages_sr.properties
    templates/mail/tickets.html, tickets.txt
    templates/staff/login.html, home.html, scan.html, manifest.html, orders.html, order.html,
                    departures.html, denied.html, error.html, fragments.html
    static/staff/assets/staff.css, scan.js, print.js
    (qr-scanner WebJar, served at /staff/assets/vendor/)
  src/test/java/mk/galeb/booking/...
deploy/
  galeb-booking.service                   systemd unit of the app
  Caddyfile
  backup-db.sh                            nightly backup (installed as /usr/local/sbin/galeb-backup)
  galeb-backup.service, galeb-backup.timer
  env.example                             list of environment variables (no secrets)
  backup.env.example                      the backup's settings (no secrets)
```

---

## 7. Payment gateway

Third-party pages list Komercijalna banka under **both CaSys cPay and NestPay**. **Ask the bank
which one your merchant agreement uses**, and request the test account and integration guide. The
backend uses one interface with two implementations, so the choice doesn't block development. A
`FakeGateway` (dev profile only) lets the whole flow run before the bank's credentials arrive.

### How both gateways work (hosted payment page)

1. The backend builds a set of form fields (merchant ID, order ID, amount, currency, return URLs,
   language) and a **hash** made with the merchant's secret key.
2. The browser auto-submits that form to the bank's page. The customer enters their card there,
   with 3-D Secure. **Card data never reaches our servers**, which keeps the card-security (PCI)
   obligations at the lightest level, SAQ-A.
3. The bank sends the **browser** back with a **POST** to our OK or Fail URL, carrying the result
   and a hash. These URLs are on the API (`https://api.galeb.mk/payments/return`), which checks
   everything and then redirects (303) to the static result page on galeb.mk.
4. If the customer closes the tab after paying, the return never arrives. A scheduled job asks the
   gateway's **order-status API** about every order still `PENDING`. If the gateway also offers a
   server-to-server notification, use it as a second channel (`/payments/notify`).
5. The VPS has a **fixed IP address**. If the bank allow-lists IPs for its status API, give it
   that address.

### Interface

```java
public interface PaymentGateway {

    /** Fields for the auto-submitting form to the bank's page. */
    PaymentForm buildPaymentForm(PaymentRequest request);

    /** Check the hash of the bank's return POST and read the result. Throws on a bad hash. */
    GatewayResult verifyReturn(Map<String, String> params) throws InvalidGatewaySignatureException;

    /** Ask the bank for an order's state (for reconciliation). Throws if the bank can't be asked. */
    GatewayStatusReport queryStatus(String gatewayOrderId);
}

/** What the bank needs for one payment; keeps the gateways independent of the order model */
public record PaymentRequest(String gatewayOrderId, long amountMkd, String description, SiteLocale locale,
                             URI okUrl, URI failUrl) {}

public record PaymentForm(URI action, Map<String, String> fields) {}

public record GatewayResult(String gatewayOrderId, boolean approved, long amountMinor,
                            String currency, String reference, String errorMessage) {}

public enum GatewayStatus { APPROVED, DECLINED, PENDING, NOT_FOUND }

/** Amount and reference too: a late approval is checked like a return, and refunds need the reference */
public record GatewayStatusReport(GatewayStatus status, Long amountMinor, String currency, String reference) {}
```

The implementation is chosen with `booking.gateway.type` (`cpay`, `nestpay`, `fake`) through
`@ConditionalOnProperty`. The application refuses to start with `fake` in the `prod` profile.

### Rules

- The amount is sent in the unit the gateway expects (many expect minor units, amount × 100;
  check the bank's guide). The currency is MKD (ISO 807).
- On return, **check all of these**:
  - the hash
  - that `gatewayOrderId` exists
  - that amount and currency match the order exactly
  - that the order is still `PENDING`

  Anything else is logged and the order goes to `NEEDS_REVIEW`.
- `gateway_order_id` is unique and never reused. A repeated return or notification for an order
  that's already paid changes nothing: status changes are
  `UPDATE orders SET status = 'PAID' … WHERE id = ? AND status = 'PENDING'`, and the code checks
  the affected-row count.
- Every request, return, notification and status check is stored in `payment_events`, without
  card data (the gateway doesn't send it anyway).
- Refunds go through the bank's merchant portal in version 1. The admin page marks the order
  `REFUNDED` and its tickets `VOID`.
- **The passenger cancels online** (`SelfCancellation`, `booking.self-cancel`, off until the company
  sets its policy): from the booking's page (`/book/result?order=…`, keyed by the order's public id,
  which only the buyer has; a ticket's QR code can't cancel anything), for the whole booking, until
  `deadline` before the departure from Ohrid (Skopje time) and only while no ticket is used and the
  office hasn't cancelled the departure. The tickets void and the seats free at once; the order
  becomes `REFUND_DUE` with `refund_due_mkd` = the price less `fee-percent` (rounded to whole
  denars), the passenger gets a confirmation email, and the office refunds that amount in the bank
  portal and marks it `REFUNDED` (orders page notice, morning report). It takes the seat lock, then
  the order, then the coupons (`FOR UPDATE OF c`, as a scan locks them first); a scan waiting on
  them finds the ticket void (`markUsed` requires a `VALID` ticket), so a scan and a cancellation at
  once have one winner. Asking again answers the same.

---

## 8. Purchase flow and order statuses

### Flow

```
1. Timetable (galeb.mk/mk/trips?from=OHR&to=BEG): the Ohrid trip's button links to
   /mk/book?run=R3-1745&to=BEG
2. Checkout page
   GET https://api.galeb.mk/booking/options?run=R3-1745&to=BEG&date=2026-12-20
     → times, available ticket types and prices, seats left, sales open?
   Customer enters date, passengers (name, type, one-way/return), email (twice), phone,
   and accepts the terms.
3. POST https://api.galeb.mk/orders
     check scope, date, cutoff, ticket types → compute prices → lock the quota → hold seats
     (PENDING, held_until = now + hold time) → build the gateway form
   ← { orderId, amountMkd, heldUntil, gateway: { action, fields } }
4. Browser auto-submits the form → bank's payment page
5. Bank → browser POST → https://api.galeb.mk/payments/return
     verify → PENDING → PAID → issue tickets and coupons → ISSUED → send the email
     (after the transaction commits; @TransactionalEventListener + @Async)
   ← 303 → https://galeb.mk/mk/book/result?order=<publicId>
6. Result page: GET /orders/<publicId> (checked every few seconds until a final status)
   → shows tickets with QR codes, "email sent to …", download PDF
7. @Scheduled (every 2 min): ask the gateway about PENDING orders older than 10 min;
   retry failed emails; issue tickets for PAID orders without tickets
```

### Order statuses

```
            ┌──────── bank declines ───────► FAILED
            │
 PENDING ───┼──────── bank approves ───────► PAID ──► ISSUED ──► REFUNDED / CANCELLED
            │                                                   ├──► REBOOKED (cancelled departure)
            │                                                   └──► REFUND_DUE (passenger cancelled) ──► REFUNDED
            └──────── hold expires, bank never approved ──► EXPIRED
```

- **Departure cancelled by the office** ([§18](#18-operations)): a payment that arrives
  afterwards goes to `NEEDS_REVIEW` even within its hold, and a `PAID` order not yet issued goes
  there too instead of getting tickets. `REBOOKED`: paid, and the passenger took a ticket for
  another departure at the ticket office instead of a refund; the money stays, the online tickets
  are void.

- **Approved after the hold expired** (found late by reconciliation):
  - If the quota still has room, issue the tickets as normal.
  - If not, set `NEEDS_REVIEW` and alert the office to refund or add a seat.
- **Reconciliation** (`ReconciliationJob`, every 2 minutes) asks the bank about orders still
  `PENDING` 10 minutes after they were made. Only a definite answer changes an order:
  - `APPROVED`: handled like a return (amount checked, seats checked if the hold ran out).
  - `DECLINED`: `FAILED`.
  - `NOT_FOUND` 60 minutes after the order: `EXPIRED`.
  - Still `PENDING` at the bank after 60 minutes: `NEEDS_REVIEW` (never `EXPIRED`, since it may
    yet be paid, and nothing asks the bank about an expired order again).
  - The bank can't be asked: the order stays `PENDING` and is asked again; the office gets an
    alert, at most hourly.
- Every payment change takes the departure's seat lock first, then the order row, like creating
  an order, and is retried on deadlock. A return and a status check arriving together pay the
  order once.
- `PAID` and `ISSUED` are separate, so a failure while making tickets or QR codes never loses a
  payment. The scheduled job retries `PAID` orders that have no tickets yet.
- The email is sent only after the order reaches `ISSUED`. A failed email never undoes the
  booking; it's retried, and the result page always shows the tickets.

---

## 9. Database

MySQL 8.4 LTS on the VPS, listening on `127.0.0.1` only. InnoDB, `utf8mb4`. Flyway applies migrations
when the app starts. All times are stored in **UTC**; travel dates are Skopje calendar dates.

```sql
-- backend/src/main/resources/db/migration/V1__init.sql

CREATE TABLE run_quota (
  run_id        VARCHAR(16)  NOT NULL,
  travel_date   DATE         NOT NULL,
  capacity      SMALLINT UNSIGNED NOT NULL,
  sales_closed  BOOLEAN      NOT NULL DEFAULT FALSE,
  PRIMARY KEY (run_id, travel_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE orders (
  id                BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  public_id         CHAR(22)     NOT NULL UNIQUE,          -- random, base64url, used in URLs
  run_id            VARCHAR(16)  NOT NULL,
  route_id          VARCHAR(8)   NOT NULL,
  to_city           VARCHAR(8)   NOT NULL,
  travel_date       DATE         NOT NULL,
  departure_time    CHAR(5)      NOT NULL,                 -- "HH:mm", Skopje time
  email             VARCHAR(254) NOT NULL,
  phone             VARCHAR(32)  NOT NULL,
  locale            ENUM('mk','en','sr') NOT NULL,
  amount_mkd        INT UNSIGNED NOT NULL,
  status            ENUM('PENDING','PAID','ISSUED','FAILED','EXPIRED',
                         'CANCELLED','REFUNDED','NEEDS_REVIEW') NOT NULL DEFAULT 'PENDING',
  gateway           ENUM('cpay','nestpay','fake') NOT NULL,
  gateway_order_id  VARCHAR(64)  NOT NULL UNIQUE,
  gateway_ref       VARCHAR(128) NULL,
  held_until        DATETIME     NOT NULL,
  created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  paid_at           DATETIME     NULL,
  issued_at         DATETIME     NULL,
  INDEX idx_orders_run (run_id, travel_date, status),
  INDEX idx_orders_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Passengers are added to the order before payment (so the price and hold are exact);
-- tickets are created from them when the order is paid.
CREATE TABLE order_passengers (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id        BIGINT UNSIGNED NOT NULL,
  passenger_name  VARCHAR(120) NOT NULL,
  passenger_type  ENUM('adult','student','child') NOT NULL,
  fare            ENUM('one_way','return') NOT NULL,
  price_mkd       INT UNSIGNED NOT NULL,
  FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE tickets (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id        BIGINT UNSIGNED NOT NULL,
  ticket_no       CHAR(10)     NOT NULL UNIQUE,            -- printed code, e.g. "GL7K3M9QX2"
  passenger_name  VARCHAR(120) NOT NULL,
  passenger_type  ENUM('adult','student','child') NOT NULL,
  fare            ENUM('one_way','return') NOT NULL,
  price_mkd       INT UNSIGNED NOT NULL,
  qr_token        VARCHAR(160) NOT NULL UNIQUE,
  status          ENUM('VALID','VOID') NOT NULL DEFAULT 'VALID',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ticket_coupons (
  id                BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  ticket_id         BIGINT UNSIGNED NOT NULL,
  leg               ENUM('outbound','return') NOT NULL,
  run_id            VARCHAR(16)  NULL,                     -- set for outbound, NULL for an open return
  travel_date       DATE         NULL,                     -- set for outbound
  valid_from        DATE         NOT NULL,
  valid_until       DATE         NOT NULL,
  used_at           DATETIME     NULL,
  used_run_id       VARCHAR(16)  NULL,
  used_travel_date  DATE         NULL,
  used_by_staff_id  INT UNSIGNED NULL,
  UNIQUE KEY uq_coupon (ticket_id, leg),
  FOREIGN KEY (ticket_id) REFERENCES tickets(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE payment_events (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id    BIGINT UNSIGNED NULL,
  kind        ENUM('request','return','notify','status_check','refund') NOT NULL,
  hash_valid  BOOLEAN NULL,
  payload     JSON NOT NULL,                               -- never contains card data
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_payment_events_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE email_log (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id    BIGINT UNSIGNED NOT NULL,
  status      ENUM('QUEUED','SENT','FAILED') NOT NULL,
  attempts    TINYINT UNSIGNED NOT NULL DEFAULT 0,
  last_error  TEXT NULL,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE staff_users (
  id             INT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  username       VARCHAR(64)  NOT NULL UNIQUE,
  password_hash  VARCHAR(255) NOT NULL,                    -- Spring Security DelegatingPasswordEncoder (argon2/bcrypt)
  role           ENUM('DRIVER','ADMIN') NOT NULL,
  active         BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ShedLock (scheduled jobs run once)
CREATE TABLE shedlock (
  name        VARCHAR(64)  NOT NULL PRIMARY KEY,
  lock_until  TIMESTAMP(3) NOT NULL,
  locked_at   TIMESTAMP(3) NOT NULL,
  locked_by   VARCHAR(255) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

Staff sessions use the normal servlet session (in memory). Drivers sign in again after a restart.
If that becomes a problem, add Spring Session JDBC.

### Seat check (`QuotaService`, inside one `@Transactional` method)

```sql
-- READ COMMITTED; retried on deadlock. ON DUPLICATE KEY (not INSERT IGNORE) locks an existing row
-- exclusively, so buyers racing to create the row can't deadlock on a shared lock.
INSERT INTO run_quota (run_id, travel_date, capacity) VALUES (?, ?, ?)          -- default-quota
  ON DUPLICATE KEY UPDATE capacity = capacity;
SELECT capacity, sales_closed FROM run_quota WHERE run_id = ? AND travel_date = ? FOR UPDATE;
SELECT COUNT(*) AS used
  FROM order_passengers p JOIN orders o ON o.id = p.order_id
 WHERE o.run_id = ? AND o.travel_date = ?
   AND (o.status IN ('PAID','ISSUED')
        OR (o.status = 'NEEDS_REVIEW' AND o.paid_at IS NOT NULL)
        OR (o.status = 'PENDING' AND o.held_until > ?));                        -- now, from the app's Clock
-- if used + requested <= capacity and not sales_closed: insert order and passengers, commit
```

---

## 10. API

Base URL: **`https://api.galeb.mk`** (dev: `http://localhost:8080`). The API takes and returns JSON,
except the gateway return, which is a form POST. Errors look like
`{ "error": "CODE", "message": "…" }`, and the frontend shows translated text for each code.

Cross-origin requests are allowed only from `https://galeb.mk` (dev: `http://localhost:3000`,
`http://localhost:4200`). The public endpoints use no cookies.

### Public

#### `GET /booking/options?run=&to=&date=`

```json
{
  "run": "R3-1745",
  "routeId": "R3",
  "from": "OHR",
  "to": "BEG",
  "date": "2026-12-20",
  "departureTime": "17:45",
  "arrivalTime": "04:30",
  "arrivalDayOffset": 1,
  "international": true,
  "fares": {
    "adult":   { "one_way": 2700, "return": 4700 },
    "student": null,
    "child":   { "one_way": 1350, "return": 2350 }
  },
  "returnValidUntil": "2027-03-20",
  "seatsLeft": 7,
  "salesOpen": true,
  "closedReason": null
}
```

`closedReason` is one of `CUTOFF_PASSED`, `SOLD_OUT`, `SALES_CLOSED`, `OUT_OF_WINDOW`,
`NO_SERVICE`. When sales are closed, `seatsLeft` is `0`.

`to=SKP` also finds the routes via Bitola, which price Skopje as `SKPBIT`; the answer (and the
order) then has `"to": "SKPBIT"`, with that fare (R5, R9: 1050 MKD one-way, no return).

`student` is either `null` or `{ "return": <price> }`. It never has a `one_way` price. For example,
Ohrid → Bitola returns `"student": { "return": 420 }`.

#### `POST /orders`

```json
{
  "run": "R3-1745",
  "to": "BEG",
  "date": "2026-12-20",
  "locale": "mk",
  "email": "customer@example.com",
  "phone": "+38970123456",
  "passengers": [
    { "name": "Ana Petrovska", "type": "adult", "fare": "return" },
    { "name": "Marko Petrovski", "type": "child", "fare": "return" }
  ],
  "acceptTerms": true,
  "captchaToken": "…"
}
```

→ `201`

```json
{
  "orderId": "q3Z8…",
  "amountMkd": 7050,
  "heldUntil": "2026-12-05T14:32:00Z",
  "gateway": { "action": "https://…bank…", "method": "POST", "fields": { "…": "…" } }
}
```

Errors:

| Status | Codes |
|---|---|
| 422 | `INVALID_INPUT`, `NOT_BOOKABLE` (not from Ohrid or not intercity), `TYPE_NOT_AVAILABLE` (for example a one-way student ticket, a student ticket on a fare without a student price, or a child ticket on a domestic fare), `TOO_MANY_PASSENGERS`, `TERMS_NOT_ACCEPTED`, `CAPTCHA_FAILED` |
| 410 | `CUTOFF_PASSED`, `OUT_OF_WINDOW`, `NO_SERVICE`, `SALES_CLOSED` |
| 409 | `SOLD_OUT` (with `seatsLeft`) |
| 429 | `RATE_LIMITED` (with a `Retry-After` header) |

Field errors come as `INVALID_INPUT` with `details.fields` (`{ "email": "…" }`). The `Location`
header of the `201` points to `/orders/{orderId}`.

#### `POST /payments/return` (form POST from the bank, through the customer's browser)

Verifies the result, moves the order on, then sends a `303` to
`https://galeb.mk/{locale}/book/result?order={publicId}`. Always redirects, even on errors; the
result page shows the status.

#### `POST /payments/notify` (only if the gateway offers server-to-server notification)

Same checks as the return. Answers in whatever format the gateway expects.

#### `GET /orders/{publicId}`

```json
{
  "status": "ISSUED",
  "run": "R3-1745", "to": "BEG", "date": "2026-12-20",
  "departureTime": "17:45", "arrivalTime": "04:30", "arrivalDayOffset": 1,
  "amountMkd": 7050,
  "emailMasked": "c•••••r@example.com",
  "emailStatus": "SENT",
  "tickets": [
    {
      "ticketNo": "GL7K3M9QX2",
      "name": "Ana Petrovska",
      "type": "adult",
      "fare": "return",
      "returnValidUntil": "2027-03-20",
      "qrUrl": "https://api.galeb.mk/tickets/{token}/qr.png",
      "viewUrl": "https://galeb.mk/mk/ticket?t={token}"
    }
  ],
  "pdfUrl": "https://api.galeb.mk/orders/{publicId}/tickets.pdf"
}
```

`tickets` and `pdfUrl` are returned only when the status is `ISSUED`; `emailStatus` is the latest
ticket email's (`QUEUED` while being sent or retried, `SENT`, `FAILED`; the cancellation email
doesn't count). `departureCancelled` is `true` once the office cancels the departure: the result
page then says so, with the ticket office's phone, instead of showing the tickets. `publicId` is random
(128 bits) and works as the key to the order.

Errors of the ticket endpoints below: `404 ORDER_NOT_FOUND`, `404 TICKET_NOT_FOUND` (forged and
unknown tokens alike; the signature is checked before the database), `409 NOT_ISSUED` (PDF or
resend before the tickets exist), `429 RESEND_LIMIT`.

#### Other public endpoints

| Endpoint | Returns |
|---|---|
| `GET /orders/{publicId}/tickets.pdf` | PDF with one page per ticket |
| `POST /orders/{publicId}/resend` | `202`; at most 3 per hour per order |
| `POST /orders/{publicId}/cancel` `{ confirmed: true }` | `204` (also when already cancelled); `403 CANCEL_NOT_OFFERED`, `409 CANCEL_DEADLINE_PASSED` / `TICKET_USED` / `DEPARTURE_CANCELLED` / `WRONG_STATUS`. `GET /orders/{publicId}` carries `cancellation { open, until, refundMkd, feeMkd }` while offered, and `refundMkd` once `REFUND_DUE` |
| `GET /tickets/{token}` | Data for one ticket (the `/ticket` page) |
| `GET /tickets/{token}/qr.png` | QR image (PNG, `Cache-Control: private, max-age=86400`) |
| `GET /actuator/health` | `{"status":"UP"}` for uptime monitoring |

### Staff (`/staff/**`, form login, session cookie `HttpOnly; Secure; SameSite=Strict`, CSRF on)

| Endpoint | Role | Purpose |
|---|---|---|
| `GET /staff/login`, `POST /staff/login`, `POST /staff/logout` | all | Sign in and out (Spring Security form login) |
| `GET /staff` | DRIVER, ADMIN | Home: what this role can do |
| `GET /staff/scan` | DRIVER, ADMIN | Scanner page (Thymeleaf plus `scan.js`) |
| `GET /staff/runs?date=` | DRIVER, ADMIN | Departures for a run picker, JSON (including the return runs to Ohrid) |
| `GET /staff/scan/list?run=&date=` | DRIVER, ADMIN | The departure's tickets for checking offline: `{ run, date, at, listed, complete, tickets: { key: OPEN\|USED\|VOID } }`; no names, numbers or tokens |
| `POST /staff/scan` `{ token, run, date, scanId?, scannedAt? }` | DRIVER, ADMIN | Check a ticket and mark the coupon used (JSON; `token` is the QR content or a typed ticket number; `scanId` a UUID per scan, `scannedAt` only for a scan queued offline) |
| `GET /staff/manifest?run=&date=` | DRIVER, ADMIN | Passenger list (printable HTML; `?format=json`) |
| `GET /staff/orders?date=&status=&run=&paidFrom=&paidTo=&q=` | ADMIN | Search orders; `&format=csv` exports them for the bank statement |
| `GET /staff/orders/{publicId}` | ADMIN | One order: passengers, tickets, scans, emails, bank messages, actions |
| `POST /staff/orders/{publicId}/resend` `email?` | ADMIN | Resend the tickets (no hourly limit), optionally to a corrected address |
| `POST /staff/orders/{publicId}/refund` `confirmed` | ADMIN | Mark refunded (after refunding in the bank portal): tickets void, seats free |
| `POST /staff/orders/{publicId}/issue` | ADMIN | A paid order in review gets its tickets after all |
| `POST /staff/orders/{publicId}/cancel` `confirmed` | ADMIN | An order in review the bank never charged: CANCELLED |
| `POST /staff/orders/{publicId}/rebook` `note` | ADMIN | Paid order of a cancelled departure, given another departure at the ticket office: REBOOKED, tickets void |
| `POST /staff/tickets/{ticketNo}/void` | ADMIN | Void one ticket (its seat stays counted) |
| `GET /staff/departures?date=` | ADMIN | Online seats per departure from Ohrid |
| `POST /staff/quota` `run, date, capacity, salesClosed` | ADMIN | Change a departure's quota or close its online sales (a cancelled one stays closed) |
| `POST /staff/departures/cancel` `run, date, confirmed` | ADMIN | Cancel a departure (today or later): sales close, later payments go to review |
| `POST /staff/departures/notify` `run, date, confirmed` | ADMIN | Email every paid, unsettled order of the cancelled departure not yet told |
| `POST /staff/departures/restore` `run, date` | ADMIN | Take a cancellation back, only while nobody has been emailed; sales stay closed |

Unauthenticated page requests go to the sign-in page; the scanner's JSON calls get a bare `401`
(or `403` for an expired CSRF token), and the page sends the driver to sign in again. Staff pages
send a strict Content Security Policy (nothing from other sites; camera allowed for the scanner).
Sign-in failures are counted per username and address (5 in 15 minutes) and per address (20),
so someone else can't lock a driver out before a shift. Each attempt is counted before its password
is checked (and taken back when it's right), so guesses sent all at once get no more tries. Sessions
last 12 hours. Every staff request checks the account in the database: turning it off, or setting a
new password or role, ends its open sessions at their next request (`staff_users.credentials_version`).

The staff pages are served by the backend itself, so they stay off the public Angular site and
the sitemap, and their cookies never leave `api.galeb.mk`.

---

## 11. Tickets, QR codes and checking tickets

### Token

```
G1.<base64url(ticket id, 16 random bytes)>.<base64url(Ed25519 signature of "G1." + id)>
```

- Exactly 112 characters (`G1.` + 22 + `.` + 86), which fits easily in a QR code (error
  correction level M, ZXing).
- **What is signed:** the ASCII bytes of everything before the second dot, i.e.
  `"G1." + base64url(id)`. base64url is without padding. The offline scanner checks exactly this.
- Only the canonical spelling is valid: the unused low bits of each part's last character must
  be zero (re-encode and compare), so a ticket has exactly one token and duplicates can be found
  by the token string.
- **Ed25519** (built into the JDK): the backend signs with the private key. The scanner can check
  a ticket **offline** with the public key, which can't be used to make tickets.
- The token contains no personal data. Everything else is looked up on the server.
- `ticket_no` (for example `GL7K3M9QX2`, 10 characters, no look-alike letters) is printed under
  the QR so staff can type it in when scanning fails.
- `TicketTokenSigner` accepts several public keys (`booking.tickets.public-keys`), so the signing
  key can be replaced without making issued tickets invalid.

### Scanner page (`https://api.galeb.mk/staff/scan`)

- A phone web page: the driver signs in and picks today's run (for example "R1 05:30 Ohrid →
  Skopje" or "R2 08:00 Skopje → Ohrid").
- Camera scanning with the browser's `BarcodeDetector`, or the `qr-scanner` library where that's
  missing. There's also a field to type `ticket_no`.
- Server decision for a scan made on a run and date (`ScanService`):

| Run is… | Coupon checked | Valid when |
|---|---|---|
| An Ohrid departure (route starts in `OHR`) | `outbound` | `run_id` and `travel_date` match, not used, ticket `VALID` |
| A run back to Ohrid | `return` | Ticket fare is `return` (adult, student or child), the route has the fare `<ticket.to>-OHR`, the date is within `valid_from`…`valid_until`, not used, ticket `VALID` |

- Marking a coupon used is
  `UPDATE ticket_coupons SET used_at = … WHERE id = ? AND used_at IS NULL`, so two phones
  scanning the same ticket at once can't both succeed.
- The scanner shows a full-screen green or red result with the passenger name, the type
  (student/child: **"check ID"**) and one of these reasons: `VALID`, `ALREADY_USED` (when and on
  which run), `WRONG_RUN`, `WRONG_DATE`, `EXPIRED`, `VOID`, `INVALID`.
- The scan's date is the run's date (the day it left its first stop), and only today or yesterday
  can be scanned: the picker offers today's runs and yesterday's overnight ones (Belgrade 21:30 →
  Ohrid). A refused scan doesn't use the ticket up.
- Camera reading comes from the `qr-scanner` library (served by the backend, not a CDN), which
  uses the phone's `BarcodeDetector` where there is one and its own decoder elsewhere (iPhones).
- Voiding one ticket doesn't free its seat (seats are counted per passenger of a paid order);
  refunding the whole order does.
- **Every scan has an id** (`scanId`, a UUID made by the phone), stored on the coupon it uses
  (`used_scan_id`). The same scan sent again, because its answer was lost on a weak signal, gets
  `VALID` again instead of `ALREADY_USED`; another scan of the ticket is a second use.
- **Offline** (`offline.js`): a request that fails, takes over 6 seconds, or gets `502`/`503`/`504`
  counts as no connection. Then:
  - A QR code's signature is checked on the phone (WebCrypto Ed25519, the page's public keys,
    the same canonical-spelling rule as the server). Forged: the usual red "not our ticket".
    Genuine: an **amber** screen, never green, saying the ticket is genuine but its departure,
    date and use (or a refund) weren't checked. Whether to board on it is the company's rule.
  - The genuine scan is queued in the phone's `localStorage` (per signed-in user) and sent, oldest
    first, when the page loads, when the phone comes back online, every 30 seconds, and after each
    live scan. A banner shows how many wait; the recent list shows each one's result once sent.
    Sent scans are removed (a token opens the ticket's page). Scanning a waiting ticket again for
    the same departure sends that scan, not a second one that would later look like a second use.
  - A typed ticket number can't be checked offline (it has no signature): the page says so and
    queues nothing. Neither does a phone whose browser can't check Ed25519 signatures. The server
    takes `scannedAt` only with a QR code (else `INVALID_INPUT`), so a past time can't widen
    which departures a typed number marks used.
  - The server judges a queued scan as of `scannedAt`: its day (or the day before, for overnight
    runs), no more than 36 hours old and not in the future (5 minutes' clock skew allowed); the
    coupon's `used_at` is the scan's time. Every queued scan is recorded in `offline_scans` with
    its result. The morning report counts them per staff account (one with far more than the
    others is worth a look) and lists those refused, since the passenger may have ridden.
  - The page doesn't reload itself for a new day while it has no connection.
- **The departure's list** (`OfflineLists`): for a run from Ohrid the page fetches its tickets when
  the run is picked, on load, when the phone comes back online, and every 5 minutes while open.
  Each ticket is only a key (SHA-256 of the token's id part, 16 bytes in base64url: it identifies
  a ticket only to someone holding its code) and `OPEN`, `USED` or `VOID`. `complete` means the
  list can't grow: online sales have closed and no paid order waits for its tickets. Under the
  run picker the page shows how many tickets the list has and when it was fetched. Offline, a
  genuine QR code is then:
  - `VOID` or `USED` on the list, or missing from a complete list: **red** ("Поништен", "Веќе
    искористен", "Не за овој автобус"), nothing queued.
  - `OPEN`: amber "На списокот" with the list's time (it may have been used on another phone or
    refunded since). Queued, and marked used in the phone's copy.
  - Missing from a list that can still grow: amber "Не е на списокот" (bought since, or another
    departure). Queued.
  - Runs back to Ohrid have no list (return tickets are open-dated): amber as before.

  Kept in `localStorage` per signed-in user; lists of other days and other users are dropped when
  the page opens, and the user's own on sign-out.

### Passenger list (manifest)

The list for each run and date shows ticket number, name, type, destination, and whether the
ticket has been scanned. It can be printed as a fallback for drivers without a phone.

---

## 12. Email and PDF

### Sending

| Phase | Option |
|---|---|
| Start | Spring Mail through the existing **cPanel mailbox** `tickets@galeb.mk` (`mail.galeb.mk`, port 465, SSL, authenticated). galeb.mk's SPF and DKIM are already managed in cPanel (**Email Deliverability**); add a **DMARC** record (`p=none` first, then `quarantine`). The VPS doesn't send mail itself; many VPS providers block port 25 anyway, and a fresh VPS IP has no sending reputation. |
| If mail lands in spam or hits the hourly limit | A transactional provider (Brevo (EU), Postmark or Amazon SES) through SMTP or its HTTP API, with its DKIM records added to the galeb.mk zone in cPanel. |

The volume is small: at most 8 departures × quota per day.

### Content (Thymeleaf template, in the language of the booking, mk/en/sr)

- Subject: `Вашите билети: Охрид → Белград, 20.12.2026, 17:45` (and the en/sr equivalents).
- Booking reference and status "Paid".
- Route, date, **departure from Ohrid** (time and the real Ohrid boarding point, with a map link),
  arrival time (with "+1 day" where it applies).
- One block per ticket:
  - the **QR code**, embedded inline (`cid:`, `MimeMessageHelper.addInline`), because Gmail and
    Outlook block `data:` images
  - the ticket number and passenger name
  - type (adult / student / child)
  - fare (one-way, or return valid until …)
  - price
- Notes:
  - arrive 15–20 minutes early (from the FAQ)
  - student and child tickets need ID or proof of age
  - how to use the return (show the same QR on the way back; call to reserve on international
    lines)
- Total paid and the bank reference.
- Links: view tickets online, download PDF, terms of sale, refund policy.
- Company details and contact (+389 46 260 339, info@galeb.mk).
- Attachment: a PDF with the same tickets, one per page.
- Both an HTML and a plain-text version. Use simple table-based HTML so it renders in Outlook.

How it runs:
- `TicketIssuer` listens for `OrderPaid` (published after the payment commits). In one
  transaction, with the order row locked and only while it is `PAID`: a ticket per passenger
  (unique per passenger in the database), its coupons, `PAID → ISSUED`, and an `email_log` row.
  It's database work only, so the bank return's redirect isn't held up.
- After the commit the email is sent on a virtual thread; the QR images and PDF are made then.
  A sender claims its `email_log` row by moving `next_attempt_at` forward, so two senders never
  send the same row.
- A failed send is tried again after 1, 5, 15 and 60 minutes; after the 5th failure the row is
  `FAILED` and the office gets an alert. The result page still shows the tickets.
- `TicketDeliveryJob` (every minute, ShedLock) sends emails that are due and issues orders left
  `PAID` for over a minute (the app stopped between payment and tickets).
- Resend: `POST /orders/{publicId}/resend`, only for `ISSUED` orders, always to the order's own
  address, at most 3 per hour (counted with the order row locked).
- The subject, From name and text are UTF-8 (MIME-encoded headers). Dates use a fixed
  `dd.MM.yyyy`, not the JDK's locale formats.

### PDF

OpenPDF, one A6 page per ticket, with the same content as the email block and a large QR.
**Embed a TTF with Cyrillic glyphs** (`fonts/OpenSans-*.ttf`, the site's body font, Identity-H).
The standard PDF fonts can't show Macedonian or Serbian text. Open Sans has no arrow (→), so the
PDF writes routes with an en dash (Охрид – Скопје); the email keeps the arrow.

---

## 13. Frontend changes

Following `CLAUDE.md`: **frontend-design** for direction, then **ui-ux-pro-max**
(`--stack angular`) while building, then a **web-design-guidelines** review of the changed files.

### New files

| File | Purpose |
|---|---|
| `src/environments/environment.ts`, `environment.development.ts` | `apiBaseUrl`: `https://api.galeb.mk` / `http://localhost:8080` |
| `src/app/services/api.config.ts` | `API_BASE_URL` injection token, provided from the environment |
| `src/app/services/booking.service.ts` | `options()`, `createOrder()`, `order()`, `resend()`, auto-submitting the gateway form |
| `src/app/components/booking-checkout/booking-checkout.component.{ts,html}` | `/book` checkout page |
| `src/app/components/booking-result/booking-result.component.{ts,html}` | `/book/result`: checks status, shows tickets |
| `src/app/components/ticket-view/ticket-view.component.{ts,html}` | `/ticket?t=…`: one ticket with its QR, for showing on a phone |
| `src/app/components/legal-page/…` | Terms of sale, refund policy, privacy policy (three languages) |
| `src/app/utils/booking-eligibility.util.ts` | `canBookOnline(trip, mode)`, plus date and cutoff helpers that mirror the backend for the interface |

### Changed files

| File | Change |
|---|---|
| `angular.json` | `fileReplacements` for the development environment |
| `src/app/app.routes.ts` | Add `book`, `book/result`, `ticket` (lazy-loaded, `noindex`) and `terms`, `refunds`, `privacy` (indexed) |
| `src/app/app.config.ts` | `provideHttpClient(withFetch())`, `API_BASE_URL` |
| `src/app/services/ticket.service.ts` | Deleted with the Obilet links |
| `src/app/components/trip-selector/trip-selector.component.{ts,html}` | Ohrid intercity trips get a `routerLink` to `/book` (same tab, no "opens in new window" label); other trips say "tickets at the counter or on the bus". The table and mobile cards both change. Relabel the student column "Student (return)" |
| `src/app/components/trip-selector/trip-selector.models.ts` | Comment on `studentTicketMKD`: price of a student return ticket |
| `src/app/data/trip-selector.data.ts` | Add the Ohrid boarding point (address and coordinates) |
| `src/app/services/analytics.service.ts` | GA4 ecommerce: `begin_checkout` (on submit) and `purchase` (on the result page, once per order: `begin_checkout` keeps the order in `localStorage`, and only that browser sends its `purchase`, so opening the result page again from the ticket email doesn't count it twice) with `value` and `currency: 'MKD'`, behind the existing consent; new `BookingSource` values |
| `src/app/components/faq/faq.component.ts` | Update Q1, Q2 and Q5 (they assume Obilet only); add questions on online tickets from Ohrid, QR codes, returns, refunds, and student and child proof |
| `src/app/components/site-footer/…` | Links to terms, refunds and privacy; Visa/Mastercard logos as the bank requires |
| `src/locale/messages*.xlf` | All new text with `@@` IDs; `ng extract-i18n`, then translate en and sr |
| `src/root/sitemap.xml` | Add the legal pages (not the booking pages) |
| `package.json` | `export-timetable` script; `esbuild` as a dev dependency |

### Prerendering

The booking pages are prerendered as **empty shells**, like the timetable today
(`host: { ngSkipHydration: 'true' }`), and load their data in the browser. Their parameters are in
the **query string** (`?run=…`, `?order=…`, `?t=…`), so one prerendered page serves every order
and ticket. `.htaccess` doesn't change. Never call the API during prerendering (check
`isPlatformBrowser`).

### Checkout page

**Summary at the top:**
- Ohrid → destination
- departure and arrival time ("+1 day" where it applies)
- the Ohrid boarding point
- link back to the timetable

**Date:**
- A native `<input type="date">` with `min` set to today (or tomorrow once the cutoff has passed)
  and `max` set to the end of the booking window.
- Changing the date reloads seats and prices.

**Passengers (1…9):**
- name (`autocomplete="name"`)
- type: adult / student (only when the fare has a student price) / child 4–10 (only on
  international fares)
- one-way or return:
  - hidden for adults and children when the fare has no return price
  - for students the fare is always return, and the choice isn't shown

**Contact:**
- email and confirm email (`type="email"`, `autocomplete="email"`)
- phone (`type="tel"`, `autocomplete="tel"`)

**Terms:**
- a checkbox linked to the terms of sale and refund policy

**Total, then "Pay":**
- the button shows the amount and is disabled while sending
- the card logos and "You'll be taken to Komercijalna banka's secure payment page" appear under it

**Errors:**
- shown next to the field, with `aria-describedby`
- after a failed submit, focus moves to the first error
- "Sold out" and "Sales closed" appear as a status message that points to the ticket office or the
  bus, or another departure

**Result page states:**

| State | Shows |
|---|---|
| Waiting | Spinner and "Confirming your payment…" (checks again for up to 2 min) |
| Issued | Tickets |
| Failed / expired | Explanation and a "Try again" link |
| Unclear (still pending after 2 min) | "We'll email you as soon as the bank confirms", plus the contact phone |

---

## 14. Security

- **The backend decides everything that matters:** eligibility, price, seat count, order status.
  The client sends only choices.
- **Gateway:** check hash, amount, currency, order ID and current status before marking anything
  paid. Status changes are conditional updates, so a repeated return changes nothing.
- **Unguessable IDs:** `public_id` (128-bit random from `SecureRandom`) and ticket tokens
  (signed). Never use counting numbers in URLs.
- **Keys stay out of analytics and referrers:** `?t=` (ticket token) and `?order=` (order id)
  open a ticket or an order. The site strips both from the page address and referrer it reports
  to Google Analytics (`index.html` for the first page, `AnalyticsService` for the rest), sets
  `<meta name="referrer" content="strict-origin-when-cross-origin">` so other sites see only
  `galeb.mk`, and links out from the ticket page with `rel="noreferrer"`.
- **Spring Security setup:**
  - Public API (`/booking/**`, `/orders/**`, `/tickets/**`): no sessions, no cookies, CSRF off.
    Cross-origin access only from `https://galeb.mk`.
  - `/payments/return` and `/payments/notify`: open to the bank (no CORS, no CSRF); protected by
    the gateway hash.
  - `/staff/**`: form login, roles `DRIVER` and `ADMIN`, CSRF on, session cookie `Secure`,
    `HttpOnly`, `SameSite=Strict`. Lock-out after repeated failed logins.
  - Actuator: only `health` is exposed (no details), so the uptime monitor can reach it through
    Caddy. Mail is left out of it, so an SMTP hiccup doesn't report the API as down.
- **QR signing key:** the Ed25519 private key lives only in the backend's environment
  (`/etc/galeb-booking/env`, mode 600). Write down how to replace it (old tickets stay valid while
  both public keys are accepted).
- **Abuse:**
  - Bucket4j rate limits per IP: a tight one on `POST /orders`, a looser one on the rest of the
    public API and on `/payments/return` (anyone can post a "result" there, and each is recorded;
    a forged one keeps only its field names). `resend` has its own limit (3 an hour per order);
    `/staff/login` has the sign-in lock-out above. A bank notification from the bank's servers would not be limited. The client IP
    comes from Caddy's `X-Forwarded-For` (`server.forward-headers-strategy=framework`; trust only
    `127.0.0.1`).
  - Cloudflare Turnstile on checkout, so bots can't fill the quota with seat holds.
  - Holds expire after 15 minutes.
- **Transport:** HTTPS only (Caddy, automatic certificates), with HSTS.
- **Server hardening** in [§15](#15-vps-setup-and-deployment): SSH keys only, firewall, automatic
  security updates, MySQL not reachable from outside.
- **Logs:** hide email and phone in logs (`Masking`). No card data ever exists on our side.
- **Secrets:** environment file on the VPS. Never in git; `deploy/env.example` lists names only.
- **Content Security Policy** on galeb.mk, if one is added later, must allow `connect-src` to
  `https://api.galeb.mk` and form posts to the bank's page.

---

## 15. VPS setup and deployment

### VPS

| | |
|---|---|
| Provider | An EU provider (for example Hetzner, Germany/Finland) or a Macedonian provider. **Open the account in the company's name.** |
| Size | 2 vCPU, 2–4 GB RAM, 40 GB disk |
| OS | Ubuntu 24.04 LTS |
| Cost | About €5–10 per month, plus off-server backup storage |

### One-time setup

1. **DNS:** in cPanel → **Zone Editor** for galeb.mk, add an `A` record (and `AAAA` if there's IPv6)
   `api` → the VPS IP. The website and mail stay on cPanel.
2. **Access and hardening:**
   - a `deploy` user with sudo; SSH keys only (`PasswordAuthentication no`, `PermitRootLogin no`)
   - `ufw`: allow 22, 80 and 443 only
   - `fail2ban` for SSH
   - `unattended-upgrades` for security updates
   - time zone UTC, NTP on
3. **Software:** Temurin 25 JRE (`temurin-25-jre` from the Adoptium APT repository), MySQL 8.4 LTS
   from Oracle's MySQL APT repository (Ubuntu 24.04's own MySQL 8.0 is past its end of life)
   (`bind-address = 127.0.0.1`,
   run `mysql_secure_installation`), Caddy.
4. **Database:**
   ```sql
   CREATE DATABASE galeb_booking CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'galeb'@'localhost' IDENTIFIED BY '…';
   GRANT ALL PRIVILEGES ON galeb_booking.* TO 'galeb'@'localhost';
   ```
   Flyway creates the tables when the app first starts.
5. **App user and folders:**
   - system user `galeb` without a login shell
   - `/opt/galeb-booking/` for the JAR
   - `/etc/galeb-booking/env` for secrets (owner root, group galeb, mode 640)
6. **Copying the deploy files** (from a checkout of the repo; they keep Unix line endings,
   `.gitattributes`):
   ```
   sudo install -m 644 deploy/galeb-booking.service deploy/galeb-backup.service      deploy/galeb-backup.timer /etc/systemd/system/
   sudo install -m 644 deploy/Caddyfile /etc/caddy/Caddyfile
   sudo install -m 700 deploy/backup-db.sh /usr/local/sbin/galeb-backup
   sudo install -o root -g galeb -m 640 deploy/env.example /etc/galeb-booking/env   # then fill in
   sudo systemctl daemon-reload
   ```
7. **The app** (`deploy/galeb-booking.service`): runs the JAR as `galeb` with the environment
   file, restarts on failure, and sees a read-only system and a private `/tmp`. Start it with
   `systemctl enable --now galeb-booking`; logs with `journalctl -u galeb-booking`.
8. **Caddy** (`deploy/Caddyfile`): HTTPS for `api.galeb.mk` (certificate automatic), compression,
   and every path to `127.0.0.1:8080`. It adds no headers of its own: the app sends HSTS (behind
   Caddy too, tested), the staff pages' CSP and the Permissions-Policy that allows the camera. It
   keeps no access log, because addresses carry ticket tokens and order ids. After changes:
   `caddy validate --config /etc/caddy/Caddyfile`, then `systemctl reload caddy`.
9. **Backups** (`deploy/backup-db.sh`, `galeb-backup.service`, `galeb-backup.timer`; settings in
   `deploy/backup.env.example`):
   - nightly at 01:30 UTC: `mysqldump --single-transaction` → gzip, kept on the server 7 days
   - `restic` copies the dump **and `/etc/galeb-booking`** off the server, encrypted (for example
     to a Hetzner Storage Box or S3-compatible storage); 30 days kept
   - a heartbeat monitor alerts when a night's backup doesn't arrive
   - a read-only MySQL user `galeb_backup`; its password in `/etc/galeb-booking/backup.cnf`
   - enable: `systemctl enable --now galeb-backup.timer`; one run now: `systemctl start galeb-backup`
10. **Keys and secrets outside the server.** `/etc/galeb-booking/env` holds the ticket signing key
    and the bank secret. A restored database with a new signing key would make every ticket already
    sold scan as invalid, so the key must survive losing the server: it's in the encrypted restic
    backup, and the company keeps the restic repository password (and, to be safe, the ticket
    key pair) in its password manager.
11. **Restore test** (before launch, then twice a year): into a scratch database, never over the
    live one:
    ```
    set -a; . /etc/galeb-booking/restic.env; set +a
    restic snapshots --tag galeb-booking
    restic restore latest --tag galeb-booking --target /root/restore
    sudo mysql -e 'CREATE DATABASE galeb_restore CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci'
    gunzip -c /root/restore/var/backups/galeb-booking/galeb_booking-<newest>.sql.gz | sudo mysql galeb_restore
    sudo mysql -e 'SELECT COUNT(*) FROM galeb_restore.orders; SELECT COUNT(*) FROM galeb_booking.orders'
    sudo mysql -e 'DROP DATABASE galeb_restore'; rm -rf /root/restore
    ```
    Losing the whole server: a new VPS set up as above, the env file from the backup, the dump
    restored into `galeb_booking`, then the app started (Flyway sees the schema is current).
12. **Monitoring:** an external uptime check (for example UptimeRobot or Better Stack) on
    `https://api.galeb.mk/actuator/health`, alerting by email; and the backup heartbeat above.
13. **Staff accounts:** run the JAR with `--create-admin=<username>` (or `--create-driver=<username>`)
    as the service's user, with the service's environment, exactly as systemd reads it (not with
    `source`, which treats quotes, spaces and `$` differently):
    ```
    sudo systemd-run --pty --wait --collect --uid=galeb -p EnvironmentFile=/etc/galeb-booking/env       /usr/bin/java -jar /opt/galeb-booking/booking.jar --create-admin=<username>
    ```
    (to confirm on the VPS). It starts without the web server, asks for the password twice (at
    least 12 characters; read from standard input when there's no terminal), saves it and exits.
    The same command resets a forgotten password; `--disable-staff=<username>` stops an account
    from signing in. Both end the account's open sessions. The password is never an argument, so
    it stays out of the shell history and the process list.
14. **cPanel mail:** create the `tickets@galeb.mk` mailbox; confirm SPF and DKIM in **Email
    Deliverability**; add DMARC in **Zone Editor**.

### Releasing

**Website** (unchanged process):
```
npm run export-timetable      # whenever prices or timetable changed
npm run build                 # → dist/ad-galeb/browser, upload to public_html as today
```

**Backend:**
```
cd backend && ./mvnw verify   # tests incl. Testcontainers (needs Docker locally)
scp target/booking.jar deploy@api.galeb.mk:/tmp/    # the pom names it booking.jar
ssh deploy@api.galeb.mk 'sudo install -o galeb -m 640 /tmp/booking.jar /opt/galeb-booking/booking.jar \
  && sudo systemctl restart galeb-booking'
```

- Flyway migrates the database on startup. Migrations must stay backwards-compatible for one
  release.
- A restart takes a few seconds. A bank return that arrives during it fails, but reconciliation
  picks the order up. Release outside peak booking times (early afternoon).
- Later: a GitHub Actions workflow that builds, tests and deploys over SSH on a tag.

---

## 16. Configuration

`application.yml` (values from environment variables in production):

```yaml
spring:
  datasource:
    url: ${DB_URL:jdbc:mysql://127.0.0.1:3306/galeb_booking}
    username: ${DB_USER}
    password: ${DB_PASSWORD}
  mail:
    host: ${SMTP_HOST:mail.galeb.mk}
    port: ${SMTP_PORT:465}
    username: ${SMTP_USER:tickets@galeb.mk}
    password: ${SMTP_PASSWORD}
    properties.mail.smtp.ssl.enable: true
  threads.virtual.enabled: true
server:
  port: 8080
  address: 127.0.0.1               # only Caddy, on the same server, reaches the app
  forward-headers-strategy: framework
management:
  endpoints.web.exposure.include: health
  endpoint.health.show-details: never
  health.mail.enabled: false

booking:
  public-site-url: https://galeb.mk
  public-api-url: https://api.galeb.mk
  cors-allowed-origins: https://galeb.mk
  default-quota: 10
  sales-cutoff: 60m
  booking-window-days: 60
  hold-time: 15m
  max-tickets-per-order: 9
  return-validity-days: ${RETURN_VALIDITY_DAYS}   # to be decided by the company
  child-discount: 0.5
  child-rounding: UP_TO_10                        # to be decided
  closed-dates: []
  service-until: 2027-10-04                       # end of the published timetable (GTFS)
  mail-from: "АД Галеб <tickets@galeb.mk>"
  office-alert-email: info@galeb.mk
  self-cancel:                                    # passengers cancelling online (§5)
    enabled: ${SELF_CANCEL_ENABLED:false}         # off until the refund policy is set
    deadline: ${SELF_CANCEL_DEADLINE:24h}         # before the departure from Ohrid; placeholder
    fee-percent: ${SELF_CANCEL_FEE_PERCENT:10}    # kept from the price; placeholder
  gateway:
    type: ${GATEWAY_TYPE}                         # cpay | nestpay | fake (dev only)
    mode: ${GATEWAY_MODE:test}                    # test | live
    merchant-id: ${GATEWAY_MERCHANT_ID}
    merchant-name: ${GATEWAY_MERCHANT_NAME}
    secret: ${GATEWAY_SECRET}
    payment-url: ${GATEWAY_PAYMENT_URL}
    status-url: ${GATEWAY_STATUS_URL}
    api-user: ${GATEWAY_API_USER:}
    api-password: ${GATEWAY_API_PASSWORD:}
  tickets:
    signing-key: ${TICKET_SIGNING_KEY}            # base64 PKCS#8 Ed25519 private key
    public-keys: ${TICKET_PUBLIC_KEYS}            # comma-separated base64 X.509 public keys
  turnstile:
    enabled: true                                 # false in dev and tests
    secret: ${TURNSTILE_SECRET}
    verify-url: https://challenges.cloudflare.com/turnstile/v0/siteverify
  rate-limit:                                     # per client IP
    orders-per-ten-minutes: 10
    requests-per-minute: 120
  reconciliation:
    check-after: 10m                              # ask the bank about PENDING orders this old
    give-up-after: 60m                            # then EXPIRED (bank: not found) or NEEDS_REVIEW
    batch-size: 50
  jobs:
    enabled: true                                 # false in tests, which run the jobs directly
```

Mail has 10-second connect, read and write timeouts (`spring.mail.properties.mail.smtp.*`), so a
hung mail server never holds up a job; alerts are sent in the background.

`application-dev.yml`:
- local MySQL (or Testcontainers' dev mode)
- `gateway.type: fake`
- CORS for `http://localhost:3000` and `http://localhost:4200`
- mail to a local catcher (Mailpit)
- Turnstile test keys

All `booking.*` settings bind to one `@ConfigurationProperties` record that's validated at
startup. The app won't start with a missing secret, or with `fake` in `prod`.

Settings the company must decide:

| Setting | Suggested |
|---|---|
| `default-quota` | 10 seats per departure |
| `sales-cutoff` | 60 minutes |
| `booking-window-days` | 60 |
| `max-tickets-per-order` | 9 |
| `return-validity-days` | ? |
| `child-rounding` | round up to 10 MKD? |
| `closed-dates` | ? |
| `self-cancel.enabled`, `.deadline`, `.fee-percent` | off; 24 hours and 10% are placeholders until the company sets its refund policy (open question 8). The refunds page must then say the same |

`hold-time` is 15 minutes, no shorter than the bank's payment-page session timeout.

---

## 17. Testing

### Backend (`./mvnw verify`)

| Area | What to check | How |
|---|---|---|
| Timetable | `timetable.json` loads; Ohrid fares match [§4](#4-ticket-types-and-pricing-rules); every run points to an existing route | Unit test |
| Eligibility | Only `OHR` and intercity; destination is a later stop on the run's route; `SKP` vs `SKPBIT` on R5/R9 (only `SKPBIT` has an Ohrid price there) | Unit tests, parameterised |
| Dates and cutoff | Skopje time zone, including the switch to and from summer time; booking window; closed dates; GTFS validity end | Unit tests with a fixed `Clock` |
| Ticket types | Student only as a return and only where a student price exists (one-way student rejected); student return allowed on `OHR-SKPBIT`; child only on international fares; adult and child return rejected on `OHR-KUM` and `OHR-SKPBIT` | Unit tests |
| Prices | Every Ohrid fare; child rounding; totals | Unit tests |
| Quota | Holds, expiry; **two parallel orders for the last seat → one 201, one 409** | `@SpringBootTest` with Testcontainers MySQL, two threads and a `CountDownLatch` |
| Gateway | Hash building and checking against the bank's sample values; tampered amount, unknown order and repeated return are all rejected or ignored | Unit tests plus MockMvc |
| Order statuses | PENDING→PAID→ISSUED; late approval with and without room; email failure doesn't undo the order | Integration tests |
| Tokens | Sign and verify; changed or forged token fails; key replacement | Unit tests |
| Scanner rules | Each result code in [§11](#11-tickets-qr-codes-and-checking-tickets); return coupons only on the right corridor; two parallel scans → one `VALID`, one `ALREADY_USED` | Integration tests |
| Security | Staff endpoints need login and role; CORS rejects other origins; CSRF on staff forms | MockMvc with `spring-security-test` |
| Email and PDF | Template renders in all three languages; Cyrillic in the PDF | Snapshot tests, plus a manual look in Mailpit |

### Frontend (Vitest)

- Checkout form: which types appear for a domestic vs international fare; student forces return;
  validation; error focus.
- The existing `trip-selector.component.spec.ts`: Ohrid trips link to `/book`; others have no booking link.

### End to end, in the bank's test environment

- Successful payment → email arrives with working QR codes → scan → second scan says
  `ALREADY_USED`.
- Declined card, cancel on the bank page, and closing the tab after paying (reconciliation must
  issue the tickets).
- Two browsers buying the last seat.
- Return coupon scanned on R2 (valid) and on R6 for a via-Kičevo Skopje ticket (`WRONG_RUN`).
- Email in Gmail (web and Android), Outlook (web and desktop) and Apple Mail, in all three
  languages.
- QR scanning from a phone screen at low brightness, and from a printed PDF.
- Keyboard-only and screen-reader pass through checkout (web-design-guidelines).

### CI (`.github/workflows/ci.yml`)

Every push and pull request, on every branch: `npm ci`, `src/icons.css` up to date
(`npm run icons` changes nothing), `ng test`, the production build; and `./mvnw verify` on
Java 25 with MySQL in Docker. The backend job fails if any test is skipped: the Testcontainers
tests skip themselves without Docker. CI deploys nothing; `deploy.yml` deploys `master` to cPanel
(the site only) and runs `ng test` first.

---

## 18. Operations

- **Daily report email** (`DailyReport`, 06:00) to the office: tickets sold per departure for
  the day, revenue, refunds and rebookings, cancelled departures with paid orders still to settle
  (and any passenger not yet told), orders in `NEEDS_REVIEW`.
- **Passenger lists** printable per departure; drivers scan with phones.
- **Alerts** by email to `office-alert-email`:
  - `NEEDS_REVIEW` orders
  - more than 3 email failures in a row
  - reconciliation errors
  
  The uptime monitor alerts if the API is down.
- **Bank settlement:** compare the bank's daily or monthly statement with `orders` (CSV export
  from the admin).
- **Logs:** `journalctl -u galeb-booking`; payment events in the database.
- **Backups:** nightly, off the server, 30 days, restore tested ([§15](#15-vps-setup-and-deployment)).
- **Server upkeep:** security updates apply automatically. Once a month, check that a reboot
  isn't pending, there's free disk space, and the backups worked.
- **Price or timetable change:** edit `trip-selector.data.ts`, run `npm run export-timetable`,
  then release **both** the website and the backend.
- **Cancelled bus** (Departures page, `DepartureCancellations`), in three steps:
  1. **Cancel the departure.** Online sales close and stay closed; a payment that still arrives
     goes to review without tickets. Can be taken back while no passenger has been emailed.
  2. **Notify the passengers.** One email per paid order not yet refunded or rebooked
     (`email_log.kind = 'cancellation'`, no attachments, in the booking's language): the
     departure is cancelled; the passenger chooses a full refund to the card or a ticket for
     another departure, arranged **only at the ticket office** (phone and booking reference).
     A payment that arrives after this step is emailed by itself (and goes to review); pressing
     it again reaches only orders whose email failed. A cancellation email that fails after
     every retry alerts the office to call the passenger. Unpaid orders get no email.
  3. **Settle each order at the ticket office**, as the passenger chooses: refund in the bank
     portal and mark `REFUNDED`, or issue a ticket at the counter and mark `REBOOKED` with a note
     of what was given. Issuing a cancelled departure's order in review is refused.
- **Booking cancelled by the passenger online** (`REFUND_DUE`): the orders page and the morning
  report list it with the amount to refund (the price less the fee). Refund it in the bank portal,
  then mark it refunded on the order's page; its tickets are already void and its seats free.

  Each step takes the departure's seat lock first, like payments, so a payment lands either before
  the cancellation (and is notified) or after it (and goes to review).

---

## 19. Legal and compliance

Before the bank switches on live payments, usually required on the site:

- [ ] Terms of sale (who sells, what the ticket includes, baggage, boarding rules, student and
      child proof, returns, what happens if a bus is cancelled)
- [ ] Refund and cancellation policy (deadlines, fees, how to ask). Online cancelling is built but
      off; its deadline and fee are placeholders (24 hours, 10%) until this is decided, and the
      refunds page must describe it when it is switched on
- [ ] Privacy policy under North Macedonia's 2020 data protection law, which follows GDPR: what is
      collected (name, email, phone), why, how long it's kept, who receives it (bank, VPS
      provider, email provider), the customer's rights. (Drivers' phones keep no personal data:
      the offline list holds only ticket hashes and states, [§11](#11-tickets-qr-codes-and-checking-tickets).)
- [ ] Full company details: name, address, tax number, registration number, contact
- [ ] Prices shown in MKD, card logos, and a line saying the payment is processed by Komercijalna
      banka

Confirm with the company's accountant:

- [ ] **Fiscal receipts and VAT** for online card sales: is a fiscal receipt or e-invoice
      required for each sale, and how is it issued?
- [ ] How long order and ticket records must be kept (accounting rules), and when personal data
      can then be deleted

Confirm with Obilet / the contract:

- [ ] Selling the same departures directly is allowed

Hosting:

- [ ] The VPS provider is in the EU or North Macedonia, and a data processing agreement is in
      place with it, as the privacy law requires for a processor of personal data

---

## 20. Implementation plan

Effort is for one developer alone, roughly; working with Claude Code, the development part comes
to about **6–9 working days**. Neither figure includes waiting for the bank or the company.

### Phase 0: decisions and accounts (company, bank). Start now.

- [ ] Komercijalna banka:
  - [ ] gateway type (cPay or NestPay)
  - [ ] merchant agreement
  - [ ] test credentials and integration guide (hash, fields, status API, notification)
  - [ ] their site requirements
  - [ ] whether they need the server's IP address
- [ ] Order the VPS in the company's name; add the `api.galeb.mk` DNS record
- [ ] Company answers to [Open questions](#21-open-questions) (quota, cutoff, return validity,
      child rounding, under-4s, student return validity, refund policy, Ohrid boarding point)
- [ ] Accountant: fiscal receipts, VAT, record keeping
- [ ] Check the Obilet contract

**Done when:** every company setting in [§16](#16-configuration) has a value, the VPS is reachable
by SSH, and the bank's test account works.

### Phase 1: groundwork (≈ 2 days alone): done 2026-12-06

- [x] `backend/` Spring Boot project (Maven wrapper; Web, Validation, Security, JDBC, Flyway,
      Mail, Thymeleaf, Actuator, Testcontainers). ShedLock, ZXing, OpenPDF and Bucket4j come in
      the phases that use them
- [x] `V1__init.sql`; `BookingProperties`; `ClockConfig`; error handling (`ApiError`)
- [x] Place for the Ohrid boarding point (`OHRID_BOARDING_POINT`, `null` until the company
      confirms it); comment on `studentTicketMKD`
- [x] `scripts/export-timetable.mjs`, `npm run export-timetable`, committed `timetable.json`,
      `TimetableLoader` and its tests
- [x] Local setup: `compose.yaml` (MySQL, Mailpit), `dev` profile, `FakeGateway`, `spring-boot:test-run`

**Done when:** `./mvnw verify` passes, and `GET /actuator/health` and a timetable lookup work
locally.

### Phase 2: booking core (≈ 5 days alone): done 2026-12-08

- [x] `BookingRules` (eligibility and pricing) with full unit tests ([§17](#17-testing))
- [x] `QuotaService` with the locking transaction (READ COMMITTED, `INSERT … ON DUPLICATE KEY
      UPDATE` then `SELECT … FOR UPDATE`, retried on deadlock), plus the parallel test
- [x] `GET /booking/options`, `POST /orders` (with `FakeGateway`)
- [x] CORS, rate limiting (Bucket4j per IP), Turnstile check (before the seat lock, fails closed)
- [x] Website: searches for Skopje also find the routes via Bitola (`SKPBIT`)
- [x] Testcontainers tests (`OrderFlowTests`, `BookingApplicationTests`) pass against MySQL 8.4

**Done when:** all eligibility, pricing and quota tests pass, and two parallel orders for the last
seat give one `201` and one `409`.

### Phase 3: payment (≈ 4 days alone): bank-independent part done 2026-12-08

- [ ] `CpayGateway` or `NestpayGateway` (whichever the bank uses): waits for the bank's guide.
      Its status call must time out within 10 s (the job's lock assumes 50 checks × 10 s), and
      it must throw, never answer `NOT_FOUND`, when the bank can't be reached
- [x] `POST /payments/return` (303 to `/{locale}/book/result`), `payment_events`
- [ ] `POST /payments/notify`: only if the bank's gateway offers it
- [x] Status changes PENDING → PAID / FAILED / NEEDS_REVIEW, handling repeats (`PaymentResults`)
- [x] `ReconciliationJob` (status query, late approvals, `NEEDS_REVIEW`, `EXPIRED`) with ShedLock
- [x] `GET /orders/{publicId}` (without tickets until phase 4), office alerts (`OfficeAlerts`)
- [x] Fake bank page `/dev/fake-gateway` (approve or decline by hand), fake gateway only

**Done when:** in the bank's test environment, an approved payment, a declined payment, a
cancellation and a closed tab all end in the right status.

### Phase 4: tickets, QR, PDF, email (≈ 4 days alone): built and tested 2026-12-08; real-mailbox check pending

- [x] `TicketIssuer`: ticket numbers, coupons; `TicketTokenSigner` (Ed25519, checks at startup
      that its public key is accepted)
- [x] `QrCodeRenderer`, `TicketPdfRenderer` (embedded font), `TicketController`, PDF endpoint
- [x] Thymeleaf email templates mk/en/sr (HTML and plain text), inline QR, PDF attachment,
      `email_log`, retries (`TicketDeliveryJob`), resend endpoint
- [x] PAID → ISSUED after the tickets are created; email after commit
- [ ] One real send through the cPanel mailbox, looked at in Gmail and Outlook (needs the
      mailbox password on the server)

**Done when:** a test payment produces an email that displays correctly in Gmail and Outlook, and
its QR codes decode to valid tokens.

### Phase 5: frontend (≈ 6 days alone): built 2026-12-09; browser purchase check pending

- [x] Design direction (frontend-design) for checkout, result and ticket pages
- [x] Environments and `API_BASE_URL`, `provideHttpClient`
- [x] `BookingService`, `booking-checkout`, `booking-result`, `ticket-view`
- [x] Timetable buttons: own checkout for Ohrid trips, "tickets at the counter or on the bus" for
      the rest (Obilet removed from the site, 2026-12-13); "Student (return)" label
- [x] Routes, prerendered shells
- [x] GA4 `begin_checkout` and `purchase`
- [x] i18n: extract, translate en and sr
- [x] FAQ updates; legal pages; footer links; sitemap
- [ ] Card logos in the footer and under Pay (official artwork from the bank)
- [ ] Legal pages approved by the company, with its tax and registration numbers, refund
      deadlines and fees, and how long records are kept (they are drafts from what the system does)
- [ ] Turnstile site key in `src/environments/environment.ts` (empty = every live order is refused)
- [x] web-design-guidelines review of all changed files
- [ ] A complete purchase in a browser, in all three languages, desktop and mobile
      (`./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`, `npm run build`,
      `node serve-locales.mjs`, then book from `http://localhost:3000/mk/trips`)

**Done when:** a complete purchase works in all three languages on desktop and mobile, with no
accessibility findings left open.

### Phase 6: staff tools (≈ 4 days alone): built 2026-12-13; check on drivers' phones pending

- [x] Spring Security form login, roles, `--create-admin` (also `--create-driver`, `--disable-staff`)
- [x] Scanner page (camera and manual entry), `ScanService` rules
- [x] Passenger list (printable)
- [x] Admin: orders search (and CSV), resend, refund and void, quota and closed departures;
      also issuing or closing orders in review
- [x] `DailyReport` (06:00) and alerts (ticket emails failing more than 3 times in a row)
- [x] Offline scanning (2026-12-13): signature checked on the phone, scans queued and recorded
      later; the same scan sent twice uses a ticket once. With the departure's ticket list
      (hashes only) for runs from Ohrid: used, voided and other departures' tickets are refused
      offline too. Checked against server-made tokens in Node; not yet on the drivers' phones
- [x] Cancelled departures (2026-12-13): cancel, email the passengers (mk/en/sr), settle each
      order at the ticket office as a refund or a rebooking (`REBOOKED`); late payments go to
      review
- [x] Online cancelling by the passenger (2026-12-13): the whole booking, from its page, before
      the deadline; `REFUND_DUE` until the office refunds it in the bank portal. Built and
      tested, **off** until the company sets the deadline and fee
- [ ] On the drivers' actual phones (Android and iPhone): sign in, pick a run, scan from a screen
      and from paper, in daylight

**Done when:** a driver can sign in on a phone, pick a run, and scan outbound and return coupons
with the right results.

### Phase 7: launch (≈ 3 days alone, plus bank review)

The app can't start in production before the bank's gateway adapter exists (phase 3): `prod`
refuses the fake gateway, and there is no other yet. The server can be prepared before that.

- [x] Deploy files in the repo (2026-12-13): systemd unit, Caddyfile, nightly backup with a
      timer, settings examples; checked with `systemd-analyze verify`, `caddy validate` and
      ShellCheck. The JAR is built as `target/booking.jar`
- [ ] VPS setup ([§15](#15-vps-setup-and-deployment)): hardening, JDK, MySQL, Caddy, systemd,
      backups (restore tested), uptime monitor and backup heartbeat
- [x] Caddy passes every path through to the app, `/staff/**` included, and sets no
      `Permissions-Policy`, CSP or framing headers of its own (the app sends them; a
      `camera=()` there would break the scanner only on the live site). On the VPS, check with
      `curl -sI https://api.galeb.mk/staff/login` that each header appears once
- [ ] The ticket key pair and the restic password in the company's password manager
- [ ] First start on the VPS (the deploy files were only checked for syntax, the tests ran on
      Windows): no errors in `journalctl -u galeb-booking` under the unit's sandbox; one purchase
      in the bank's test mode end to end, with the PDF, QR codes and email rendered on the
      server's JRE; a failed staff sign-in logs the phone's real address, not `127.0.0.1` (else
      the per-address sign-in limit would lock out every driver at once)
- [ ] cPanel: `tickets@galeb.mk`, SPF/DKIM/DMARC
- [ ] Production environment file with the live bank credentials and a newly generated ticket
      signing key
- [ ] The bank reviews the site and switches on live mode
- [ ] Soft launch: **R1 only** (4 departures a day, Kičevo and Skopje), small quota, for 1–2
      weeks
- [ ] Watch the reports and settlement, then open R3, R5, R7 and R9
- [ ] Staff training: scanner, passenger list, refunds

**Total:** about **28 working days** for one developer alone, or about **6–9 working days with
Claude Code**, plus time waiting for the bank and the company. Phases 1, 2, 4, 5 and 6 can be
built against `FakeGateway` before the bank's guide arrives.

### Later

- Choosing the return date (with a seat) for returns on international lines
- Cancelling one passenger of a booking online (today it's the whole booking)
- Apple Wallet / Google Wallet passes
- Opening own booking for departures from other cities (needs per-segment seat counting)

---

## 21. Open questions

| # | Question | For |
|---|---|---|
| 1 | Which gateway does Komercijalna banka use for us, cPay or NestPay? Does it offer server-to-server notification and a status API? Does it need our server's IP? | Bank |
| 2 | Which VPS provider, in whose name, and who gets access? | Company / you |
| 3 | Online seat quota per departure (one number, or per route)? | Company |
| 4 | Sales cutoff before departure, and how many days ahead people can book? | Company |
| 5 | How long are return tickets valid? Do international returns need a reserved seat? | Company |
| 6 | Child price rounding; are under-4s free and without a seat? | Company |
| 7 | Is a student return valid for the same period as an adult return? | Company |
| 8 | Refund and cancellation policy (deadlines, fees)? | Company |
| 9 | Exact Ohrid boarding point (bus station address and coordinates)? | Company |
| 10 | Fiscal receipts and VAT for online card sales; how long records are kept? | Accountant |
| 11 | Does the Obilet contract allow direct online sales of the same departures? | Company |
| 12 | ~~Should the generic "Book ticket" buttons (header, hero) keep linking to Obilet?~~ Decided 2026-12-13: Obilet is removed from the site; they open the timetable from Ohrid | Company |
| 13 | Days without service (holidays)? | Company |
| 14 | How long does the bank's payment page session last? `hold-time` (15 min) must not be shorter, and `give-up-after` (60 min) must be well past it. What does the status API return for a payment page that was opened and then abandoned or timed out? The adapter must map that to a definite `NOT_FOUND` or `DECLINED`, or such orders end up in review | Bank |

---

## 22. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Bank onboarding is slow | Launch slips | Start Phase 0 now; build against `FakeGateway` |
| Same seats sold on Obilet, at the counter and online | Overbooking | Fixed online quota; passenger list for the driver; quota can be changed per departure |
| The VPS is one more server to look after | Outage or a security problem | Automatic security updates, hardening, uptime alerts, off-server backups with a tested restore, monthly check |
| VPS failure or data loss | Lost bookings | Nightly off-server backups; the setup is documented in `deploy/` and can be rebuilt in hours |
| Payment approved but the browser never returns | Customer paid, no ticket | Reconciliation every 2 minutes plus notification; `NEEDS_REVIEW` alerts |
| Emails land in spam | Customers without tickets | Sent through galeb.mk's own mail server with SPF/DKIM/DMARC; result page always shows tickets; resend; email provider as fallback |
| Prices edited in the frontend only | Wrong charge | `timetable.json` export with a diff check; release both together; price tests |
| Copied or screenshot QR codes | Double use | Online "used" marking at the scan; name on the ticket |

---

## 23. References

- [Spring Boot reference documentation](https://docs.spring.io/spring-boot/)
- [Caddy documentation](https://caddyserver.com/docs/)
- [Testcontainers for Java](https://java.testcontainers.org/)
- [ZXing](https://github.com/zxing/zxing)
- [OpenPDF](https://github.com/LibrePDF/OpenPDF)
- [Bucket4j](https://github.com/bucket4j/bucket4j)
- [ShedLock](https://github.com/lukas-krecan/ShedLock)
- [CloudCart: cPay (CaSys) setup, lists Komercijalna Banka](https://help.cloudcart.com/en/support/solutions/articles/77000511549-settings-and-activation-of-cpay-casys-payment-method)
- [WordPress plugins tagged NestPay (lists Komercijalna banka)](https://de-ch.wordpress.org/plugins/tags/nestpay/)
- [cPanel docs: Tomcat via Containers (why Java isn't used on the cPanel account)](https://docs.cpanel.net/ea4/containers/tomcat-via-containers)
- Project files: `src/app/data/trip-selector.data.ts`, `src/app/services/ticket.service.ts`,
  `src/app/components/trip-selector/`, `src/app/services/analytics.service.ts`,
  `src/root/.htaccess`
