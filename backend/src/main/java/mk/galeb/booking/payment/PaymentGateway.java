package mk.galeb.booking.payment;

import java.util.Map;

/**
 * The bank's hosted payment page (cPay or NestPay at Komercijalna banka). The customer's browser
 * posts a signed form to the bank, pays there, and is sent back with a signed result; card data
 * never reaches this application.
 */
public interface PaymentGateway {

	/** Fields for the form the browser auto-submits to the bank's payment page */
	PaymentForm buildPaymentForm(PaymentRequest request);

	/**
	 * Checks the signature of the result the bank sent back through the browser and reads it.
	 * Callers must still compare the amount and currency with the order.
	 *
	 * @throws InvalidGatewaySignatureException when the signature is missing or wrong
	 */
	GatewayResult verifyReturn(Map<String, String> params);

	/**
	 * Asks the bank for an order's state, for payments whose return never arrived. Throws when the
	 * bank can't be asked (network, bad answer): an unknown answer must never count as "not paid".
	 */
	GatewayStatusReport queryStatus(String gatewayOrderId);

}
