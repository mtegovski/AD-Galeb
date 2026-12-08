package mk.galeb.booking.common;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * The timetable, travel dates and sales cutoffs are all in North Macedonia's local time.
 * Timestamps are stored in UTC; this class turns local dates and times into instants.
 */
public final class SkopjeTime {

	public static final ZoneId ZONE = ZoneId.of("Europe/Skopje");

	private SkopjeTime() {
	}

	/** Today's date in North Macedonia */
	public static LocalDate today(Clock clock) {
		return LocalDate.now(clock.withZone(ZONE));
	}

	/** The current local time in North Macedonia */
	public static LocalDateTime now(Clock clock) {
		return LocalDateTime.now(clock.withZone(ZONE));
	}

	/** A local date and time of day in North Macedonia, as a moment in time (handles summer time) */
	public static ZonedDateTime at(LocalDate date, LocalTime time) {
		return ZonedDateTime.of(date, time, ZONE);
	}

}
