package mk.galeb.booking.common;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Error body of every API response that is not a success. The website shows its own translated
 * text for each {@code error} code; {@code message} is for developers and logs.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(String error, String message, Map<String, Object> details) {

	public ApiError(String error, String message) {
		this(error, message, Map.of());
	}

}
