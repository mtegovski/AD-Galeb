package mk.galeb.booking.booking;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** Who travels. Students and children (4–10, lines to Serbia only) show proof when boarding. */
public enum PassengerType {

	ADULT, STUDENT, CHILD;

	/** As in the API and the database: "adult", "student", "child" */
	@JsonValue
	public String code() {
		return name().toLowerCase(Locale.ROOT);
	}

	@JsonCreator
	public static PassengerType fromCode(String code) {
		for (PassengerType type : values()) {
			if (type.code().equals(code)) {
				return type;
			}
		}
		throw new IllegalArgumentException("Unknown passenger type: " + code);
	}

}
