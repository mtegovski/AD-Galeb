package mk.galeb.booking.order;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

import mk.galeb.booking.config.BookingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Where the bank sends the customer's browser after paying (OK and fail URL alike). Always ends in
 * a redirect to the website's result page, even when the database is down: the customer may just
 * have paid, and the status check settles the order later.
 */
@RestController
class PaymentReturnController {

	private static final Logger log = LoggerFactory.getLogger(PaymentReturnController.class);

	private final PaymentResults payments;

	private final BookingProperties properties;

	PaymentReturnController(PaymentResults payments, BookingProperties properties) {
		this.payments = payments;
		this.properties = properties;
	}

	/** Gateways post the result as a form; some send it in the query string instead */
	@RequestMapping(path = "/payments/return", method = { RequestMethod.POST, RequestMethod.GET })
	ResponseEntity<Void> paymentReturn(@RequestParam Map<String, String> params) {
		Optional<PaymentResults.ReturnedOrder> order;
		try {
			order = payments.handleReturn(params);
		}
		catch (RuntimeException e) {
			log.error("Payment return could not be handled; the status check will settle it", e);
			order = Optional.empty();
		}
		URI resultPage = order
			.map(o -> resultPage(o.locale().code()).queryParam("order", o.publicId()))
			.orElseGet(() -> resultPage("mk").queryParam("error", "payment"))
			.build()
			.encode()
			.toUri();
		return ResponseEntity.status(HttpStatus.SEE_OTHER).location(resultPage).build();
	}

	private UriComponentsBuilder resultPage(String locale) {
		return UriComponentsBuilder.fromUri(properties.publicSiteUrl()).path("/{locale}/book/result")
			.uriVariables(Map.of("locale", locale));
	}

}
