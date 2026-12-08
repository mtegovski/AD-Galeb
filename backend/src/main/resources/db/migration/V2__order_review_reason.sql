-- Why an order needs the office's attention (NEEDS_REVIEW): shown in the admin and in the alert.
ALTER TABLE orders ADD COLUMN review_reason VARCHAR(255) NULL AFTER status;
