package mk.galeb.booking.common;

import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * An expected refusal (sold out, sales closed, ticket type not available…), answered with its
 * status and error code instead of a server error.
 */
public class BookingException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	private final Map<String, Object> details;

	public BookingException(HttpStatus status, String code, String message) {
		this(status, code, message, Map.of());
	}

	public BookingException(HttpStatus status, String code, String message, Map<String, Object> details) {
		super(message);
		this.status = status;
		this.code = code;
		this.details = Map.copyOf(details);
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	public Map<String, Object> details() {
		return details;
	}

}
