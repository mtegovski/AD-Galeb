#!/usr/bin/env bash
# Nightly backup of the booking database and the app's settings (docs/online-booking.md §15).
# Installed as /usr/local/sbin/galeb-backup (owner root, mode 700) and run by galeb-backup.timer.
#
# 1. mysqldump of galeb_booking (a consistent snapshot, no locks) to a gzip file kept here 7 days
# 2. restic copies it, and /etc/galeb-booking, to off-server storage, encrypted; 30 days kept there
#    /etc/galeb-booking holds the ticket signing key: without it, a restored database's tickets
#    would no longer scan as valid
# 3. pings a heartbeat monitor, if one is set, so a night without a backup raises an alert
#
# Settings: /etc/galeb-booking/backup.cnf (the MySQL backup user) and /etc/galeb-booking/restic.env
# (RESTIC_REPOSITORY, RESTIC_PASSWORD_FILE, the storage's credentials, BACKUP_HEARTBEAT_URL).
set -euo pipefail
umask 077

backup_dir=/var/backups/galeb-booking
mysql_options=/etc/galeb-booking/backup.cnf
settings_dir=/etc/galeb-booking

mkdir -p "$backup_dir"
stamp=$(date -u +%Y-%m-%dT%H%MZ)
dump="$backup_dir/galeb_booking-$stamp.sql.gz"

# --defaults-extra-file must come first; the password stays out of the process list
mysqldump --defaults-extra-file="$mysql_options" \
  --single-transaction --no-tablespaces --hex-blob --default-character-set=utf8mb4 \
  galeb_booking | gzip -9 > "$dump.part"
gzip -t "$dump.part"
mv "$dump.part" "$dump"

restic backup --quiet --tag galeb-booking "$dump" "$settings_dir"
restic forget --quiet --tag galeb-booking --keep-daily 30 --prune

# Also any half-written .part a failed night left behind
find "$backup_dir" -name 'galeb_booking-*' -mtime +7 -delete

if [[ -n "${BACKUP_HEARTBEAT_URL:-}" ]]; then
  curl -fsS -m 10 --retry 3 -o /dev/null "$BACKUP_HEARTBEAT_URL"
fi
