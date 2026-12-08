package mk.galeb.booking.booking;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.timetable.Fare;
import mk.galeb.booking.timetable.Route;
import mk.galeb.booking.timetable.Run;
import mk.galeb.booking.timetable.Stop;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * What can be booked online and at what price: departures from Ohrid only, within the booking
 * window, before the sales cutoff, and only the ticket types each fare sells. Pure rules over the
 * timetable and the clock; seat counting is {@code QuotaService}'s.
 */
@Component
public class BookingRules {

	/**
	 * Cities a customer picks that a route may price under another id: Skopje is "SKPBIT" on the
	 * routes via Bitola.
	 */
	private static final Map<String, List<String>> CITY_ALIASES = Map.of("SKP", List.of("SKP", "SKPBIT"));

	private static final int MINUTES_PER_DAY = 24 * 60;

	private final Timetable timetable;

	private final BookingProperties properties;

	private final Clock clock;

	public BookingRules(Timetable timetable, BookingProperties properties, Clock clock) {
		this.timetable = timetable;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * The trip on this run from Ohrid to {@code to} on {@code date}.
	 *
	 * @throws BookingException {@code NOT_BOOKABLE} when the run is unknown, doesn't start in
	 *                          Ohrid, or doesn't sell a fare to {@code to}
	 */
	public Departure departure(String runId, String to, LocalDate date) {
		Run run = timetable.run(runId).orElseThrow(() -> notBookable("Unknown departure " + runId));
		if (!timetable.departsFromOhrid(run)) {
			throw notBookable("Online booking is only for departures from Ohrid");
		}
		Route route = timetable.routeOf(run);
		for (String cityId : CITY_ALIASES.getOrDefault(to, List.of(to))) {
			Optional<Fare> fare = route.fare(Timetable.OHRID, cityId);
			if (fare.isPresent()) {
				Stop stop = route.stop(cityId).orElseThrow();
				int arrival = run.departure().toSecondOfDay() / 60 + stop.arrivalOffsetMin();
				return new Departure(run, route, cityId, fare.get(), date, SkopjeTime.at(date, run.departure()),
						LocalTime.ofSecondOfDay((long) (arrival % MINUTES_PER_DAY) * 60), arrival / MINUTES_PER_DAY);
			}
		}
		throw notBookable("Departure " + runId + " doesn't sell tickets from Ohrid to " + to);
	}

	/** Why the departure can't be sold now, if it can't (seat quota aside) */
	public Optional<SalesClosedReason> closedReason(Departure departure) {
		LocalDate date = departure.travelDate();
		LocalDate today = SkopjeTime.today(clock);
		if (date.isBefore(today) || date.isAfter(today.plusDays(properties.bookingWindowDays()))) {
			return Optional.of(SalesClosedReason.OUT_OF_WINDOW);
		}
		if (properties.closedDates().contains(date)
				|| (properties.serviceUntil() != null && date.isAfter(properties.serviceUntil()))) {
			return Optional.of(SalesClosedReason.NO_SERVICE);
		}
		ZonedDateTime salesClose = departure.departureAt().minus(properties.salesCutoff());
		if (!clock.instant().isBefore(salesClose.toInstant())) {
			return Optional.of(SalesClosedReason.CUTOFF_PASSED);
		}
		return Optional.empty();
	}

	/** @throws BookingException when the departure can't be sold now */
	public void requireSalesOpen(Departure departure) {
		closedReason(departure).ifPresent(reason -> {
			throw new BookingException(reason.status(), reason.name(), switch (reason) {
				case OUT_OF_WINDOW -> "Tickets for this date can't be booked online";
				case NO_SERVICE -> "There is no service on this date";
				case CUTOFF_PASSED -> "Online sales for this departure have closed";
				default -> "Online sales for this departure are closed";
			});
		});
	}

	/**
	 * The price of one ticket.
	 *
	 * @throws BookingException {@code TYPE_NOT_AVAILABLE} when the fare doesn't sell this ticket
	 */
	public int price(Fare fare, PassengerType type, FareType fareType) {
		return priceIfSold(fare, type, fareType).orElseThrow(() -> new BookingException(HttpStatus.UNPROCESSABLE_CONTENT,
				"TYPE_NOT_AVAILABLE", unavailableMessage(fare, type, fareType),
				Map.of("passengerType", type.code(), "fare", fareType.code())));
	}

	/** Every ticket the fare sells, with its price */
	public FareTable fares(Fare fare) {
		FareTable.Prices student = prices(fare, PassengerType.STUDENT);
		FareTable.Prices child = prices(fare, PassengerType.CHILD);
		return new FareTable(prices(fare, PassengerType.ADULT), student.isEmpty() ? null : student,
				child.isEmpty() ? null : child);
	}

	/** Last day the return part of a ticket for this travel date can be used */
	public LocalDate returnValidUntil(LocalDate travelDate) {
		return travelDate.plusDays(properties.returnValidityDays());
	}

	OptionalInt priceIfSold(Fare fare, PassengerType type, FareType fareType) {
		return switch (type) {
			case ADULT -> fareType == FareType.ONE_WAY ? OptionalInt.of(fare.oneWayMkd()) : of(fare.returnMkd());
			// A student ticket is always a return ticket
			case STUDENT -> fareType == FareType.RETURN ? of(fare.studentReturnMkd()) : OptionalInt.empty();
			// Children travel at a discount on lines to Serbia only
			case CHILD -> {
				if (!fare.international()) {
					yield OptionalInt.empty();
				}
				Integer adult = fareType == FareType.ONE_WAY ? fare.oneWayMkd() : fare.returnMkd();
				yield adult == null ? OptionalInt.empty() : OptionalInt.of(childPrice(adult));
			}
		};
	}

	/** The adult price less the child discount, rounded as configured */
	int childPrice(int adultPrice) {
		BigDecimal share = BigDecimal.ONE.subtract(properties.childDiscount());
		return properties.childRounding().round(BigDecimal.valueOf(adultPrice).multiply(share));
	}

	private FareTable.Prices prices(Fare fare, PassengerType type) {
		return new FareTable.Prices(boxed(priceIfSold(fare, type, FareType.ONE_WAY)),
				boxed(priceIfSold(fare, type, FareType.RETURN)));
	}

	private static String unavailableMessage(Fare fare, PassengerType type, FareType fareType) {
		if (type == PassengerType.STUDENT && fareType == FareType.ONE_WAY) {
			return "Student tickets are return tickets";
		}
		if (type == PassengerType.CHILD && !fare.international()) {
			return "Child tickets are sold only on lines to Serbia";
		}
		return "This ticket isn't sold for this trip";
	}

	private static OptionalInt of(Integer price) {
		return price == null ? OptionalInt.empty() : OptionalInt.of(price);
	}

	private static Integer boxed(OptionalInt price) {
		return price.isPresent() ? price.getAsInt() : null;
	}

	private static BookingException notBookable(String message) {
		return new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "NOT_BOOKABLE", message);
	}

}
