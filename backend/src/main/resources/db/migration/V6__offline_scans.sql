-- The scan that used a coupon: the phone's id for it, so a scan sent twice (its answer lost on a
-- weak signal, then sent again) is recognised as the same scan, not as a second use.
ALTER TABLE ticket_coupons
  ADD COLUMN used_scan_id CHAR(36) NULL AFTER used_by_staff_id,
  ADD COLUMN used_offline BOOLEAN  NOT NULL DEFAULT FALSE AFTER used_scan_id;

-- Scans a phone made without a connection and sent later, with what the server made of them.
-- One that was refused means a passenger may have ridden on a ticket that wasn't valid there.
CREATE TABLE offline_scans (
  scan_id       CHAR(36)     NOT NULL PRIMARY KEY,
  staff_user_id INT UNSIGNED NOT NULL,
  run_id        VARCHAR(16)  NOT NULL,
  travel_date   DATE         NOT NULL,
  scanned_at    DATETIME     NOT NULL,   -- UTC, as the phone recorded it
  received_at   DATETIME     NOT NULL,   -- UTC
  result        VARCHAR(16)  NOT NULL,
  ticket_no     VARCHAR(16)  NULL,       -- null when the code matched no ticket
  INDEX idx_offline_scans_received (received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
