package mk.galeb.booking.payment;

import java.net.URI;

import mk.galeb.booking.common.SiteLocale;

/**
 * What the bank needs to show its payment page for one order.
 *
 * @param gatewayOrderId unique per payment attempt, never reused
 * @param amountMkd      total in whole denars
 * @param description    shown to the customer on the bank's page
 * @param locale         language of the bank's page, where it has one
 * @param okUrl          where the bank posts an approved result
 * @param failUrl        where the bank posts a declined or cancelled result
 */
public record PaymentRequest(String gatewayOrderId, long amountMkd, String description, SiteLocale locale,
		URI okUrl, URI failUrl) {
}
