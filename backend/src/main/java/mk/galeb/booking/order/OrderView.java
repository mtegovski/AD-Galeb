package mk.galeb.booking.order;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;

/**
 * {@code GET /orders/{publicId}}: what the result page shows.
 *
 * @param heldUntil   while PENDING: when the seats are released
 * @param arrivalTime null if the departure is no longer in the timetable
 * @param emailStatus of the latest ticket email (QUEUED while being sent or retried, SENT,
 *                    FAILED); null before the tickets are issued
 * @param tickets     only when ISSUED
 * @param pdfUrl      only when ISSUED
 * @param departureCancelled the office cancelled the departure: a paid order is refunded or
 *                    rebooked at the ticket office, and its tickets aren't for boarding
 * @param cancellation whether and until when the passenger can cancel online, and the refund;
 *                    absent when it isn't offered
 * @param refundMkd   REFUND_DUE only: what the office refunds
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderView(OrderStatus status, String run, String to, LocalDate date, String departureTime,
		String arrivalTime, Integer arrivalDayOffset, int amountMkd, String emailMasked, Instant heldUntil,
		boolean departureCancelled, SelfCancellation.Offer cancellation, Integer refundMkd, List<Passenger> passengers, String emailStatus, List<Ticket> tickets,
		String pdfUrl) {

	public record Passenger(String name, PassengerType type, FareType fare, int priceMkd) {
	}

	/** @param returnValidUntil return tickets only */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Ticket(String ticketNo, String name, PassengerType type, FareType fare, LocalDate returnValidUntil,
			String qrUrl, String viewUrl) {
	}

}
