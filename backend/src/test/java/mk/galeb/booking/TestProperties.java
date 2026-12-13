package mk.galeb.booking;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import mk.galeb.booking.booking.ChildRounding;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.config.BookingProperties.Gateway;
import mk.galeb.booking.config.BookingProperties.GatewayMode;
import mk.galeb.booking.config.BookingProperties.GatewayType;
import mk.galeb.booking.config.BookingProperties.RateLimit;
import mk.galeb.booking.config.BookingProperties.Reconciliation;
import mk.galeb.booking.config.BookingProperties.Tickets;
import mk.galeb.booking.config.BookingProperties.Turnstile;

/** Settings for unit tests, matching application.yml's defaults, with a few to change per test. */
public final class TestProperties {

	/** Throwaway Ed25519 pair for development and tests (also in application-dev/-test.yml) */
	public static final String TEST_SIGNING_KEY = "MC4CAQAwBQYDK2VwBCIEIBltzJim93P6xeATO4v5tTsycZaz84eZcA/acpBokdij";

	public static final String TEST_PUBLIC_KEY = "MCowBQYDK2VwAyEAhpkj6frru+yOY63V2urEwtWyii7Byt59iPcLw1rs4I0=";

	private int defaultQuota = 10;

	private Duration salesCutoff = Duration.ofMinutes(60);

	private int bookingWindowDays = 60;

	private int maxTicketsPerOrder = 9;

	private BigDecimal childDiscount = new BigDecimal("0.5");

	private ChildRounding childRounding = ChildRounding.UP_TO_10;

	private List<LocalDate> closedDates = List.of();

	private LocalDate serviceUntil = LocalDate.of(2027, 10, 4);

	private RateLimit rateLimit = new RateLimit(10, 120);

	private Turnstile turnstile = new Turnstile(false, null,
			URI.create("https://challenges.cloudflare.com/turnstile/v0/siteverify"));

	private Tickets tickets = new Tickets(TEST_SIGNING_KEY, List.of(TEST_PUBLIC_KEY));

	public static BookingProperties defaults() {
		return new TestProperties().build();
	}

	public static TestProperties builder() {
		return new TestProperties();
	}

	public TestProperties defaultQuota(int value) {
		this.defaultQuota = value;
		return this;
	}

	public TestProperties salesCutoff(Duration value) {
		this.salesCutoff = value;
		return this;
	}

	public TestProperties bookingWindowDays(int value) {
		this.bookingWindowDays = value;
		return this;
	}

	public TestProperties maxTicketsPerOrder(int value) {
		this.maxTicketsPerOrder = value;
		return this;
	}

	public TestProperties childDiscount(String value) {
		this.childDiscount = new BigDecimal(value);
		return this;
	}

	public TestProperties childRounding(ChildRounding value) {
		this.childRounding = value;
		return this;
	}

	public TestProperties closedDates(LocalDate... values) {
		this.closedDates = List.of(values);
		return this;
	}

	public TestProperties serviceUntil(LocalDate value) {
		this.serviceUntil = value;
		return this;
	}

	public TestProperties rateLimit(int ordersPerTenMinutes, int requestsPerMinute) {
		this.rateLimit = new RateLimit(ordersPerTenMinutes, requestsPerMinute);
		return this;
	}

	public TestProperties turnstile(boolean enabled, String secret, String verifyUrl) {
		this.turnstile = new Turnstile(enabled, secret, URI.create(verifyUrl));
		return this;
	}

	public TestProperties tickets(String signingKey, List<String> publicKeys) {
		this.tickets = new Tickets(signingKey, publicKeys);
		return this;
	}

	public BookingProperties build() {
		return new BookingProperties(URI.create("https://galeb.mk"), URI.create("https://api.galeb.mk"),
				List.of("https://galeb.mk"), defaultQuota, salesCutoff, bookingWindowDays, Duration.ofMinutes(15),
				maxTicketsPerOrder, 30, childDiscount, childRounding, closedDates, serviceUntil,
				"АД Галеб <tickets@galeb.mk>", "info@galeb.mk",
				new Gateway(GatewayType.FAKE, GatewayMode.TEST, null, null, null, null, null, null, null),
				turnstile, rateLimit, new Reconciliation(Duration.ofMinutes(10), Duration.ofMinutes(60), 50),
				tickets, new BookingProperties.SelfCancel(false, Duration.ofHours(24), 10));
	}

}
