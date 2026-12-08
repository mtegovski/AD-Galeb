package mk.galeb.booking.common;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** The website's languages; a booking keeps the one it was made in, for its emails and pages. */
public enum SiteLocale {

	MK, EN, SR;

	/** As in the site's addresses and the API: "mk", "en", "sr" */
	@JsonValue
	public String code() {
		return name().toLowerCase(Locale.ROOT);
	}

	@JsonCreator
	public static SiteLocale fromCode(String code) {
		for (SiteLocale locale : values()) {
			if (locale.code().equalsIgnoreCase(code)) {
				return locale;
			}
		}
		throw new IllegalArgumentException("Unknown locale: " + code);
	}

	/** For message bundles and date formatting */
	public Locale toLocale() {
		return Locale.of(code());
	}

}
