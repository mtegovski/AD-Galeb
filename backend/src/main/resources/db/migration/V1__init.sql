-- Online booking: orders, tickets, seat quota, payment and email records, staff.
-- Timestamps are UTC; travel dates and departure times are North Macedonia local time.

-- Online seats per departure and date. Rows are created on first sale with the default quota.
CREATE TABLE run_quota (
  run_id        VARCHAR(16)       NOT NULL,
  travel_date   DATE              NOT NULL,
  capacity      SMALLINT UNSIGNED NOT NULL,
  sales_closed  BOOLEAN           NOT NULL DEFAULT FALSE,
  PRIMARY KEY (run_id, travel_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE orders (
  id                BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  public_id         CHAR(22)     NOT NULL,                 -- random, base64url; the customer's key to the order
  run_id            VARCHAR(16)  NOT NULL,
  route_id          VARCHAR(8)   NOT NULL,
  to_city           VARCHAR(8)   NOT NULL,
  travel_date       DATE         NOT NULL,
  departure_time    CHAR(5)      NOT NULL,                 -- "HH:mm" from Ohrid
  email             VARCHAR(254) NOT NULL,
  phone             VARCHAR(32)  NOT NULL,
  locale            ENUM('mk','en','sr') NOT NULL,
  amount_mkd        INT UNSIGNED NOT NULL,
  status            ENUM('PENDING','PAID','ISSUED','FAILED','EXPIRED',
                         'CANCELLED','REFUNDED','NEEDS_REVIEW') NOT NULL DEFAULT 'PENDING',
  gateway           ENUM('cpay','nestpay','fake') NOT NULL,
  gateway_order_id  VARCHAR(64)  NOT NULL,
  gateway_ref       VARCHAR(128) NULL,
  held_until        DATETIME     NOT NULL,
  created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  paid_at           DATETIME     NULL,
  issued_at         DATETIME     NULL,
  UNIQUE KEY uq_orders_public_id (public_id),
  UNIQUE KEY uq_orders_gateway_order_id (gateway_order_id),
  INDEX idx_orders_run (run_id, travel_date, status),
  INDEX idx_orders_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Passengers as ordered (and priced) before payment; tickets are made from them once paid.
CREATE TABLE order_passengers (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id        BIGINT UNSIGNED NOT NULL,
  passenger_name  VARCHAR(120) NOT NULL,
  passenger_type  ENUM('adult','student','child') NOT NULL,
  fare            ENUM('one_way','return') NOT NULL,
  price_mkd       INT UNSIGNED NOT NULL,
  CONSTRAINT fk_order_passengers_order FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE tickets (
  id              BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id        BIGINT UNSIGNED NOT NULL,
  ticket_no       CHAR(10)     NOT NULL,                   -- printed under the QR, e.g. "GL7K3M9QX2"
  passenger_name  VARCHAR(120) NOT NULL,
  passenger_type  ENUM('adult','student','child') NOT NULL,
  fare            ENUM('one_way','return') NOT NULL,
  price_mkd       INT UNSIGNED NOT NULL,
  qr_token        VARCHAR(160) NOT NULL,
  status          ENUM('VALID','VOID') NOT NULL DEFAULT 'VALID',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_tickets_ticket_no (ticket_no),
  UNIQUE KEY uq_tickets_qr_token (qr_token),
  CONSTRAINT fk_tickets_order FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- The outbound part (fixed run and date) and, for return tickets, the open return part.
CREATE TABLE ticket_coupons (
  id                BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  ticket_id         BIGINT UNSIGNED NOT NULL,
  leg               ENUM('outbound','return') NOT NULL,
  run_id            VARCHAR(16)  NULL,                     -- outbound only
  travel_date       DATE         NULL,                     -- outbound only
  valid_from        DATE         NOT NULL,
  valid_until       DATE         NOT NULL,
  used_at           DATETIME     NULL,
  used_run_id       VARCHAR(16)  NULL,
  used_travel_date  DATE         NULL,
  used_by_staff_id  INT UNSIGNED NULL,
  UNIQUE KEY uq_ticket_coupons_leg (ticket_id, leg),
  CONSTRAINT fk_ticket_coupons_ticket FOREIGN KEY (ticket_id) REFERENCES tickets(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Every request to and message from the bank (never card data).
CREATE TABLE payment_events (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id    BIGINT UNSIGNED NULL,
  kind        ENUM('request','return','notify','status_check','refund') NOT NULL,
  hash_valid  BOOLEAN  NULL,
  payload     JSON     NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_payment_events_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE email_log (
  id          BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  order_id    BIGINT UNSIGNED NOT NULL,
  status      ENUM('QUEUED','SENT','FAILED') NOT NULL,
  attempts    TINYINT UNSIGNED NOT NULL DEFAULT 0,
  last_error  TEXT     NULL,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_email_log_order FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE staff_users (
  id             INT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
  username       VARCHAR(64)  NOT NULL,
  password_hash  VARCHAR(255) NOT NULL,                    -- Spring Security encoded ({argon2}/{bcrypt}…)
  role           ENUM('DRIVER','ADMIN') NOT NULL,
  active         BOOLEAN      NOT NULL DEFAULT TRUE,
  UNIQUE KEY uq_staff_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ShedLock: each scheduled job runs once at a time
CREATE TABLE shedlock (
  name        VARCHAR(64)  NOT NULL PRIMARY KEY,
  lock_until  TIMESTAMP(3) NOT NULL,
  locked_at   TIMESTAMP(3) NOT NULL,
  locked_by   VARCHAR(255) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
