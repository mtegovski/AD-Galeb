-- One ticket per passenger, enforced by the database: two issuers racing can't make two sets
ALTER TABLE tickets
  ADD COLUMN order_passenger_id BIGINT UNSIGNED NOT NULL AFTER order_id,
  ADD UNIQUE KEY uq_tickets_order_passenger (order_passenger_id),
  ADD CONSTRAINT fk_tickets_order_passenger FOREIGN KEY (order_passenger_id) REFERENCES order_passengers(id);

-- One row per email to send: the tickets after payment, and each resend.
-- next_attempt_at: when it may be (re)tried; a sender claims a row by moving it forward.
ALTER TABLE email_log
  ADD COLUMN kind ENUM('tickets','resend') NOT NULL DEFAULT 'tickets' AFTER order_id,
  ADD COLUMN next_attempt_at DATETIME NULL AFTER attempts,
  ADD COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER last_error,
  ADD INDEX idx_email_log_due (status, next_attempt_at);

-- Paid orders still without tickets (after a crash), found by the delivery job
CREATE INDEX idx_orders_paid ON orders (status, paid_at);
