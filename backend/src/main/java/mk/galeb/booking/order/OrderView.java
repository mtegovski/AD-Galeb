package mk.galeb.booking.order;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;

/**
 * {@code GET /orders/{publicId}}: what the result page shows. Tickets are added in phase 4.
 *
 * @param heldUntil   while PENDING: when the seats are released
 * @param arrivalTime null if the departure is no longer in the timetable
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderView(OrderStatus status, String run, String to, LocalDate date, String departureTime,
		String arrivalTime, Integer arrivalDayOffset, int amountMkd, String emailMasked, Instant heldUntil,
		List<Passenger> passengers) {

	public record Passenger(String name, PassengerType type, FareType fare, int priceMkd) {
	}

}
