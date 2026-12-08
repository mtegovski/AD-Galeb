package mk.galeb.booking.payment;

import java.net.URI;
import java.util.Map;

/** A form the browser auto-submits (POST) to the bank's payment page. */
public record PaymentForm(URI action, Map<String, String> fields) {

	public PaymentForm {
		fields = Map.copyOf(fields);
	}

}
