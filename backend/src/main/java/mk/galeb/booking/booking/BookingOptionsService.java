package mk.galeb.booking.booking;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.stereotype.Service;

/** Builds the checkout page's view of a departure. */
@Service
public class BookingOptionsService {

	static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private final BookingRules rules;

	private final QuotaService quota;

	BookingOptionsService(BookingRules rules, QuotaService quota) {
		this.rules = rules;
		this.quota = quota;
	}

	/**
	 * @throws mk.galeb.booking.common.BookingException {@code NOT_BOOKABLE} when the run doesn't
	 *                                                  sell tickets from Ohrid to {@code to}
	 */
	public BookingOptions options(String runId, String to, LocalDate date) {
		Departure departure = rules.departure(runId, to, date);
		SalesClosedReason reason = rules.closedReason(departure).orElse(null);

		int seatsLeft = 0;
		if (reason == null) {
			QuotaService.Availability availability = quota.availability(runId, date);
			seatsLeft = availability.seatsLeft();
			if (availability.salesClosed()) {
				reason = SalesClosedReason.SALES_CLOSED;
			}
			else if (seatsLeft == 0) {
				reason = SalesClosedReason.SOLD_OUT;
			}
		}

		return new BookingOptions(runId, departure.route().id(), Timetable.OHRID, departure.toCityId(), date,
				format(departure.departureTime()), format(departure.arrivalTime()), departure.arrivalDayOffset(),
				departure.fare().international(), rules.fares(departure.fare()), rules.returnValidUntil(date),
				reason == null ? seatsLeft : 0, reason == null, reason);
	}

	private static String format(LocalTime time) {
		return time.format(HH_MM);
	}

}
