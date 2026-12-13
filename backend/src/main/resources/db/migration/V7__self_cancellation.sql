-- A passenger cancels online, before the deadline (booking.self-cancel): the order becomes
-- REFUND_DUE, its tickets void and its seats free. The office then refunds refund_due_mkd (the
-- price less the cancellation fee) in the bank's portal and marks the order REFUNDED.
ALTER TABLE orders
  MODIFY COLUMN status ENUM('PENDING','PAID','ISSUED','FAILED','EXPIRED',
                            'CANCELLED','REFUNDED','NEEDS_REVIEW','REBOOKED','REFUND_DUE') NOT NULL DEFAULT 'PENDING',
  ADD COLUMN refund_due_mkd INT UNSIGNED NULL AFTER amount_mkd;

-- The email confirming the passenger's cancellation and the amount to be refunded
ALTER TABLE email_log
  MODIFY COLUMN kind ENUM('tickets','resend','cancellation','cancel_confirm') NOT NULL DEFAULT 'tickets';

-- The passenger's cancellation, with the refund and fee as they were worked out
ALTER TABLE payment_events
  MODIFY COLUMN kind ENUM('request','return','notify','status_check','refund','rebooked','passenger_cancelled') NOT NULL;
