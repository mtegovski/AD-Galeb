-- Goes up whenever an account's password or role is set, or the account is turned off. Signed-in
-- sessions carry the number they started with; a session whose number is out of date ends at its
-- next request, so --disable-staff and a password reset take effect at once.
ALTER TABLE staff_users
  ADD COLUMN credentials_version INT UNSIGNED NOT NULL DEFAULT 0 AFTER active;
