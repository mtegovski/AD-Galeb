package mk.galeb.booking.order;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

/**
 * Answer to {@code POST /orders}: the website auto-submits {@code gateway} to the bank's page.
 *
 * @param orderId   the order's public id, for the result page
 * @param heldUntil seats are released if the payment isn't approved by then
 */
public record CreatedOrder(String orderId, int amountMkd, Instant heldUntil, GatewayForm gateway) {

	/** @param method always POST */
	public record GatewayForm(URI action, String method, Map<String, String> fields) {
	}

}
