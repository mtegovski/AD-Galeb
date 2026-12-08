package mk.galeb.booking.ticket;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;

/**
 * {@code GET /tickets/{token}}: one ticket, for the page that shows it on a phone.
 *
 * @param status           VALID, or VOID when cancelled
 * @param returnValidUntil last day of the return coupon; return tickets only
 * @param arrivalTime      null if the departure is no longer in the timetable
 * @param boarding         where to board in Ohrid, if known
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TicketView(String ticketNo, String name, PassengerType type, FareType fare, int priceMkd,
		TicketRepository.TicketStatus status, LocalDate returnValidUntil, String run, String from, String to,
		String fromName, String toName, LocalDate date, String departureTime, String arrivalTime,
		Integer arrivalDayOffset, Boarding boarding, SiteLocale locale, String qrUrl) {

	/** @param label may be null */
	public record Boarding(double lat, double lng, String label, String mapUrl) {
	}

}
