package mk.galeb.booking.order;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import mk.galeb.booking.booking.BookingRules;
import mk.galeb.booking.booking.Departure;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.CaptchaVerifier;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.payment.PaymentForm;
import mk.galeb.booking.payment.PaymentGateway;
import mk.galeb.booking.payment.PaymentRequest;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.timetable.Timetable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates orders: checks the trip and tickets, prices them, holds the seats and prepares the
 * bank's payment form. Everything slow or external (rules, prices, the bot check) happens before
 * the seat lock is taken; the locked transaction only counts and inserts.
 */
@Service
public class OrderService {

	private static final Logger log = LoggerFactory.getLogger(OrderService.class);

	/** Attempts when MySQL picks the transaction as a deadlock victim or times out on the lock */
	private static final int LOCK_ATTEMPTS = 3;

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

	private final BookingRules rules;

	private final QuotaService quota;

	private final OrderRepository orders;

	private final PaymentGateway gateway;

	private final CaptchaVerifier captcha;

	private final Timetable timetable;

	private final BookingProperties properties;

	private final Clock clock;

	private final TransactionTemplate transaction;

	OrderService(BookingRules rules, QuotaService quota, OrderRepository orders, PaymentGateway gateway,
			CaptchaVerifier captcha, Timetable timetable, BookingProperties properties, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.rules = rules;
		this.quota = quota;
		this.orders = orders;
		this.gateway = gateway;
		this.captcha = captcha;
		this.timetable = timetable;
		this.properties = properties;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
		// Each attempt must see orders committed by whoever held the seat lock before it
		this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
	}

	/**
	 * @throws BookingException when the order can't be made (codes in docs/online-booking.md §10)
	 */
	public CreatedOrder create(CreateOrderRequest request, String clientIp) {
		if (!Boolean.TRUE.equals(request.acceptTerms())) {
			throw unprocessable("TERMS_NOT_ACCEPTED", "The terms of sale must be accepted");
		}
		if (request.passengers().size() > properties.maxTicketsPerOrder()) {
			throw unprocessable("TOO_MANY_PASSENGERS",
					"At most " + properties.maxTicketsPerOrder() + " passengers per order");
		}

		Departure departure = rules.departure(request.run(), request.to(), request.date());
		rules.requireSalesOpen(departure);

		List<OrderRepository.NewPassenger> passengers = new ArrayList<>();
		int total = 0;
		for (CreateOrderRequest.Passenger passenger : request.passengers()) {
			int price = rules.price(departure.fare(), passenger.type(), passenger.fare());
			passengers.add(new OrderRepository.NewPassenger(normalizeName(passenger.name()), passenger.type(),
					passenger.fare(), price));
			total += price;
		}

		// Last, because a Turnstile token can be used only once: the customer shouldn't need a new
		// one because of a mistake in the form
		if (!captcha.verify(request.captchaToken(), clientIp)) {
			throw unprocessable("CAPTCHA_FAILED", "The anti-bot check failed; please try again");
		}

		Instant now = clock.instant();
		Instant heldUntil = now.plus(properties.holdTime());
		OrderRepository.NewOrder order = new OrderRepository.NewOrder(OrderIds.publicId(), departure.run().id(),
				departure.route().id(), departure.toCityId(), departure.travelDate(), departure.departureTime(),
				request.email().trim(), request.phone().trim(), request.locale(), total, gatewayName(),
				OrderIds.gatewayOrderId(), utc(heldUntil), utc(now));

		long orderId = holdSeatsAndInsert(order, passengers);

		URI returnUrl = properties.publicApiUrl().resolve("/payments/return");
		PaymentForm form = gateway.buildPaymentForm(new PaymentRequest(order.gatewayOrderId(), total,
				description(departure, request.locale()), request.locale(), returnUrl, returnUrl));
		orders.insertPaymentEvent(orderId, "request", null,
				Map.of("action", form.action().toString(), "fields", form.fields()), utc(clock.instant()));

		log.info("Order {} created: {} on {} to {}, {} passenger(s), {} MKD", order.publicId(), order.runId(),
				order.travelDate(), order.toCity(), passengers.size(), total);
		return new CreatedOrder(order.publicId(), total, heldUntil,
				new CreatedOrder.GatewayForm(form.action(), "POST", form.fields()));
	}

	/** Locks the departure's quota, checks the seats are free and inserts the order, retrying on deadlock */
	private long holdSeatsAndInsert(OrderRepository.NewOrder order, List<OrderRepository.NewPassenger> passengers) {
		for (int attempt = 1;; attempt++) {
			try {
				Long id = transaction.execute(status -> {
					quota.reserve(order.runId(), order.travelDate(), passengers.size());
					long orderId = orders.insert(order);
					orders.insertPassengers(orderId, passengers);
					return orderId;
				});
				return id;
			}
			catch (PessimisticLockingFailureException e) {
				if (attempt >= LOCK_ATTEMPTS) {
					throw e;
				}
				log.warn("Seat lock conflict on {} {}, retrying ({}/{})", order.runId(), order.travelDate(), attempt,
						LOCK_ATTEMPTS);
			}
		}
	}

	/** Shown to the customer on the bank's page, e.g. "АД Галеб: Охрид → Белград, 20.12.2026 17:45" */
	private String description(Departure departure, SiteLocale locale) {
		String company = locale == SiteLocale.EN ? "AD Galeb" : "АД Галеб";
		return "%s: %s → %s, %s %s".formatted(company, timetable.cityName(Timetable.OHRID, locale),
				timetable.cityName(departure.toCityId(), locale), departure.travelDate().format(DATE),
				departure.departureTime());
	}

	private String gatewayName() {
		return properties.gateway().type().name().toLowerCase(Locale.ROOT);
	}

	/** Trims and collapses inner spaces: "  Ana   Petrovska " → "Ana Petrovska" */
	static String normalizeName(String name) {
		return name.trim().replaceAll("\\s+", " ");
	}

	private static LocalDateTime utc(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private static BookingException unprocessable(String code, String message) {
		return new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, code, message);
	}

}
