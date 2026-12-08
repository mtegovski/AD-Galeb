package mk.galeb.booking.booking;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The ticket prices of one departure, per passenger type; {@code null} where that type isn't sold.
 * Students only ever have a return price.
 */
public record FareTable(Prices adult, Prices student, Prices child) {

	/** One-way and return price in denars; a missing one isn't sold */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Prices(@JsonProperty("one_way") Integer oneWay, @JsonProperty("return") Integer returnFare) {

		boolean isEmpty() {
			return oneWay == null && returnFare == null;
		}

	}

}
