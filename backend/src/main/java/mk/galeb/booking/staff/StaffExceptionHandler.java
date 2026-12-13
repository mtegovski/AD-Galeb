package mk.galeb.booking.staff;

import mk.galeb.booking.common.ApiError;
import mk.galeb.booking.common.BookingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.ModelAndView;

/**
 * Errors from the staff controllers: JSON for the scanner's calls, a page for everything else.
 * Ordered before the public API's handler, which would answer every staff error with JSON.
 */
@ControllerAdvice(basePackages = "mk.galeb.booking.staff")
@Order(Ordered.HIGHEST_PRECEDENCE)
class StaffExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(StaffExceptionHandler.class);

	@ExceptionHandler(Exception.class)
	Object handle(Exception e, HandlerMethod handler) {
		HttpStatusCode status;
		ApiError body;
		if (e instanceof BookingException booking) {
			status = booking.status();
			body = new ApiError(booking.code(), booking.getMessage(), booking.details());
		}
		else if (e instanceof MissingServletRequestParameterException || e instanceof MethodArgumentTypeMismatchException) {
			status = HttpStatus.UNPROCESSABLE_CONTENT;
			body = new ApiError("INVALID_INPUT", "Missing or invalid parameter");
		}
		else if (e instanceof ErrorResponse response) {
			status = response.getStatusCode();
			body = new ApiError("REQUEST_ERROR", e.getMessage());
		}
		else {
			log.error("Unexpected error on a staff page", e);
			status = HttpStatus.INTERNAL_SERVER_ERROR;
			body = new ApiError("INTERNAL_ERROR", "Something went wrong on our side");
		}

		if (returnsJson(handler)) {
			return ResponseEntity.status(status).body(body);
		}
		ModelAndView page = new ModelAndView("staff/error");
		page.setStatus(status);
		page.addObject("heading", status.is5xxServerError() ? "Грешка на серверот" : "Не успеа");
		page.addObject("message", status.is5xxServerError()
				? "Нешто не е во ред кај нас. Обидете се повторно; ако продолжи, јавете се во канцеларија."
				: StaffMessages.of(body.error(), body.message()));
		return page;
	}

	private static boolean returnsJson(HandlerMethod handler) {
		return handler != null && (AnnotatedElementUtils.hasAnnotation(handler.getMethod(), ResponseBody.class)
				|| AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), ResponseBody.class));
	}

}
