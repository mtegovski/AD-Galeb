-- A departure from Ohrid the office cancelled: online sales stay closed and payments that still
-- arrive go to review. Undone only while no passenger has been told (no cancellation email).
ALTER TABLE run_quota
  ADD COLUMN cancelled_at DATETIME    NULL AFTER sales_closed,
  ADD COLUMN cancelled_by VARCHAR(64) NULL AFTER cancelled_at;

-- REBOOKED: paid, and the passenger chose another departure at the ticket office after a
-- cancellation; the money stays with the company and the online tickets are void.
ALTER TABLE orders
  MODIFY COLUMN status ENUM('PENDING','PAID','ISSUED','FAILED','EXPIRED',
                            'CANCELLED','REFUNDED','NEEDS_REVIEW','REBOOKED') NOT NULL DEFAULT 'PENDING';

-- The email telling a passenger their departure is cancelled
ALTER TABLE email_log
  MODIFY COLUMN kind ENUM('tickets','resend','cancellation') NOT NULL DEFAULT 'tickets';

-- Who recorded a rebooking, and the ticket office's note on it
ALTER TABLE payment_events
  MODIFY COLUMN kind ENUM('request','return','notify','status_check','refund','rebooked') NOT NULL;
