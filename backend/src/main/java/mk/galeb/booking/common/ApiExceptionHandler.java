package mk.galeb.booking.common;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Turns exceptions from the public API into {@link ApiError} bodies. */
@RestControllerAdvice
class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(BookingException.class)
	ResponseEntity<ApiError> booking(BookingException e) {
		return ResponseEntity.status(e.status()).body(new ApiError(e.code(), e.getMessage(), e.details()));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException e) {
		Map<String, Object> fields = new LinkedHashMap<>();
		e.getBindingResult().getFieldErrors()
			.forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
		return invalidInput("Some fields are missing or invalid", Map.of("fields", fields));
	}

	/** Jackson's message names internal classes and fields: log it, answer with a fixed text */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiError> unreadableBody(HttpMessageNotReadableException e) {
		log.debug("Unreadable request body", e);
		return invalidInput("The request body is not valid JSON or has values of the wrong type", Map.of());
	}

	@ExceptionHandler({ MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class })
	ResponseEntity<ApiError> invalidParameter(Exception e) {
		String name = e instanceof MissingServletRequestParameterException missing ? missing.getParameterName()
				: ((MethodArgumentTypeMismatchException) e).getName();
		return invalidInput("Missing or invalid parameter: " + name, Map.of("parameter", name));
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> unexpected(Exception e) {
		// Spring's own request errors (unknown address, wrong method or content type) keep their status
		if (e instanceof ErrorResponse response) {
			HttpStatusCode status = response.getStatusCode();
			String code = switch (status.value()) {
				case 404 -> "NOT_FOUND";
				case 405 -> "METHOD_NOT_ALLOWED";
				case 406 -> "NOT_ACCEPTABLE";
				case 415 -> "UNSUPPORTED_MEDIA_TYPE";
				default -> "REQUEST_ERROR";
			};
			return ResponseEntity.status(status).body(new ApiError(code, e.getMessage()));
		}
		log.error("Unexpected error", e);
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(new ApiError("INTERNAL_ERROR", "Something went wrong on our side"));
	}

	private static ResponseEntity<ApiError> invalidInput(String message, Map<String, Object> details) {
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
			.body(new ApiError("INVALID_INPUT", message, details));
	}

}
