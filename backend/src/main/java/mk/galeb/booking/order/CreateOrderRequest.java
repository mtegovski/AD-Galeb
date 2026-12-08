package mk.galeb.booking.order;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.SiteLocale;

/**
 * {@code POST /orders}. Field rules are checked here; whether the trip and ticket types can be sold
 * is checked by the booking rules, with their own error codes.
 *
 * @param to           destination city id; "SKP" also finds Skopje via Bitola
 * @param acceptTerms  must be true (checked separately: {@code TERMS_NOT_ACCEPTED})
 * @param captchaToken from the Turnstile widget
 */
public record CreateOrderRequest(
		@NotBlank @Size(max = 16) String run,
		@NotBlank @Size(max = 8) String to,
		@NotNull LocalDate date,
		@NotNull SiteLocale locale,
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @Pattern(regexp = "^\\+?[0-9][0-9 ()/-]{5,30}$", message = "must be a phone number") String phone,
		@NotEmpty List<@Valid @NotNull Passenger> passengers,
		Boolean acceptTerms,
		@Size(max = 2048) String captchaToken) {

	/** @param name as on the ticket */
	public record Passenger(
			@NotBlank @Size(max = 120) String name,
			@NotNull PassengerType type,
			@NotNull FareType fare) {
	}

}
