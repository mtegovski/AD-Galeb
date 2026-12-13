package mk.galeb.booking.staff;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import mk.galeb.booking.common.SkopjeTime;

/** Stored UTC times shown in North Macedonia's time, and Skopje days as UTC ranges. */
public final class StaffTime {

	private StaffTime() {
	}

	/** A stored (UTC) time in North Macedonia's time; null stays null */
	public static LocalDateTime local(LocalDateTime utc) {
		return utc == null ? null : utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(SkopjeTime.ZONE).toLocalDateTime();
	}

	/** The UTC moment a Skopje day starts (summer time included) */
	public static LocalDateTime startOfDayUtc(LocalDate day) {
		return day.atStartOfDay(SkopjeTime.ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}

}
