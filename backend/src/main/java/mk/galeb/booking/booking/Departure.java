package mk.galeb.booking.booking;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;

import mk.galeb.booking.timetable.Fare;
import mk.galeb.booking.timetable.Route;
import mk.galeb.booking.timetable.Run;

/**
 * One bookable trip: a run from Ohrid to a destination on a date.
 *
 * @param toCityId         the destination as the route prices it ("SKPBIT" for Skopje via Bitola)
 * @param departureAt      when the bus leaves Ohrid
 * @param arrivalTime      local arrival time at the destination
 * @param arrivalDayOffset days after the travel date that the bus arrives (1 after midnight)
 */
public record Departure(Run run, Route route, String toCityId, Fare fare, LocalDate travelDate,
		ZonedDateTime departureAt, LocalTime arrivalTime, int arrivalDayOffset) {

	public LocalTime departureTime() {
		return run.departure();
	}

}
