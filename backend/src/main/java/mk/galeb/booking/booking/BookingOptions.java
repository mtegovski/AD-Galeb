package mk.galeb.booking.booking;

import java.time.LocalDate;

/**
 * What the checkout page shows for one departure: times, ticket prices and whether it can be
 * booked now.
 *
 * @param to               the destination as the route prices it ("SKPBIT" for Skopje via Bitola)
 * @param departureTime    "HH:mm" from Ohrid
 * @param arrivalTime      "HH:mm" at the destination
 * @param arrivalDayOffset 1 when the bus arrives after midnight
 * @param international    a line to Serbia (child tickets are sold)
 * @param closedReason     why it can't be booked now, when {@code salesOpen} is false
 */
public record BookingOptions(String run, String routeId, String from, String to, LocalDate date,
		String departureTime, String arrivalTime, int arrivalDayOffset, boolean international, FareTable fares,
		LocalDate returnValidUntil, int seatsLeft, boolean salesOpen, SalesClosedReason closedReason) {
}
