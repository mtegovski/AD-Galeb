package mk.galeb.booking.booking;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** One-way, or return (an open return back to Ohrid). */
public enum FareType {

	ONE_WAY, RETURN;

	/** As in the API and the database: "one_way", "return" */
	@JsonValue
	public String code() {
		return name().toLowerCase(Locale.ROOT);
	}

	@JsonCreator
	public static FareType fromCode(String code) {
		for (FareType type : values()) {
			if (type.code().equals(code)) {
				return type;
			}
		}
		throw new IllegalArgumentException("Unknown fare: " + code);
	}

}
