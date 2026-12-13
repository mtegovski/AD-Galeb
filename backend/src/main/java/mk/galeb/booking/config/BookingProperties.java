package mk.galeb.booking.config;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import mk.galeb.booking.booking.ChildRounding;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Settings under {@code booking.*}, checked when the application starts: it does not start with a
 * missing or invalid value.
 *
 * @param publicSiteUrl         the website, for links in emails and the redirect after payment
 * @param publicApiUrl          this API as the bank and customers reach it
 * @param corsAllowedOrigins    origins allowed to call the public API from a browser
 * @param defaultQuota          online seats per departure and date, unless changed in the admin
 * @param salesCutoff           how long before departure online sales close
 * @param bookingWindowDays     how many days ahead customers can book
 * @param holdTime              how long seats stay reserved while the customer pays
 * @param maxTicketsPerOrder    most passengers in one order
 * @param returnValidityDays    days after the outbound date that the return part stays valid
 * @param childDiscount         share taken off child fares (0.5 = 50% off)
 * @param childRounding         how a discounted child price is rounded
 * @param closedDates           days without service
 * @param serviceUntil          last day of the published timetable (GTFS feed end); null = no limit
 * @param mailFrom              sender of ticket emails
 * @param officeAlertEmail      receives alerts and the daily report
 * @param gateway               card payment gateway
 * @param turnstile             Cloudflare Turnstile bot check on checkout
 * @param rateLimit             requests allowed per client IP
 * @param reconciliation        status checks of payments whose result never came back
 */
@Validated
@ConfigurationProperties("booking")
public record BookingProperties(
		@NotNull URI publicSiteUrl,
		@NotNull URI publicApiUrl,
		@NotEmpty List<String> corsAllowedOrigins,
		@Positive int defaultQuota,
		@NotNull Duration salesCutoff,
		@Positive int bookingWindowDays,
		@NotNull Duration holdTime,
		@Positive int maxTicketsPerOrder,
		@Positive int returnValidityDays,
		@NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal childDiscount,
		@NotNull ChildRounding childRounding,
		List<LocalDate> closedDates,
		LocalDate serviceUntil,
		@NotBlank String mailFrom,
		@NotBlank String officeAlertEmail,
		@Valid @NotNull Gateway gateway,
		@Valid @NotNull Turnstile turnstile,
		@Valid @NotNull RateLimit rateLimit,
		@Valid @NotNull Reconciliation reconciliation,
		@Valid @NotNull Tickets tickets,
		@Valid @NotNull SelfCancel selfCancel) {

	public BookingProperties {
		closedDates = closedDates == null ? List.of() : List.copyOf(closedDates);
	}

	/**
	 * The bank's card payment gateway. Which fields are required depends on the gateway; each
	 * implementation checks its own when it starts.
	 */
	public record Gateway(
			@NotNull GatewayType type,
			@NotNull GatewayMode mode,
			String merchantId,
			String merchantName,
			String secret,
			URI paymentUrl,
			URI statusUrl,
			String apiUser,
			String apiPassword) {
	}

	public enum GatewayType {
		CPAY, NESTPAY,
		/** Simulated bank page for development; refused in the prod profile */
		FAKE
	}

	public enum GatewayMode {
		TEST, LIVE
	}

	/**
	 * Cloudflare Turnstile, checked before seats are held so bots can't fill the quota.
	 *
	 * @param enabled   off only in development and tests
	 * @param secret    the site's secret key, required when enabled
	 * @param verifyUrl Cloudflare's siteverify endpoint
	 */
	public record Turnstile(boolean enabled, String secret, @NotNull URI verifyUrl) {

		@AssertTrue(message = "booking.turnstile.secret is required when Turnstile is enabled")
		public boolean isSecretPresentWhenEnabled() {
			return !enabled || StringUtils.hasText(secret);
		}

	}

	/**
	 * @param ordersPerTenMinutes order attempts per client IP in ten minutes
	 * @param requestsPerMinute   other public API requests per client IP in a minute
	 */
	public record RateLimit(@Positive int ordersPerTenMinutes, @Positive int requestsPerMinute) {
	}

	/**
	 * Asking the bank about payments whose result never came back (closed tab, lost connection).
	 *
	 * @param checkAfter  how old a PENDING order must be before the bank is asked
	 * @param giveUpAfter how old it must be before the bank's "never seen it" expires it (and its
	 *                    "still pending" sends it to the office); well past the bank page's session
	 * @param batchSize   orders checked per run
	 */
	public record Reconciliation(@NotNull Duration checkAfter, @NotNull Duration giveUpAfter,
			@Positive int batchSize) {

		@AssertTrue(message = "booking.reconciliation.give-up-after must be longer than check-after")
		public boolean isGiveUpAfterCheck() {
			return checkAfter == null || giveUpAfter == null || giveUpAfter.compareTo(checkAfter) > 0;
		}

	}

	/**
	 * Keys for the tickets' QR tokens (Ed25519).
	 *
	 * @param signingKey base64 PKCS#8 private key that signs new tickets
	 * @param publicKeys base64 X.509 public keys whose tickets are accepted: the signing key's, and
	 *                   while replacing it the old one, so issued tickets stay valid
	 */
	/**
	 * Passengers cancelling online from the booking's page (docs/online-booking.md §8). The refund is
	 * then made by the office in the bank's portal.
	 *
	 * @param enabled    off until the company sets its refund policy (open question 8)
	 * @param deadline   how long before the departure from Ohrid cancelling closes
	 * @param feePercent kept from the price, rounded to whole denars
	 */
	public record SelfCancel(boolean enabled, @NotNull Duration deadline, @Min(0) @Max(100) int feePercent) {
	}

	public record Tickets(@NotBlank String signingKey, @NotEmpty List<@NotBlank String> publicKeys) {

		public Tickets {
			publicKeys = publicKeys == null ? null : List.copyOf(publicKeys);
		}

	}

}
