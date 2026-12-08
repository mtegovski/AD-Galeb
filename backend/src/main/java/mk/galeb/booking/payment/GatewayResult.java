package mk.galeb.booking.payment;

/**
 * A payment result whose signature has been checked.
 *
 * @param amountMinor  amount the bank charged, in deni (denars × 100)
 * @param currency     ISO 4217 numeric code; "807" is MKD
 * @param reference    the bank's transaction reference, when approved
 * @param errorMessage the bank's reason, when declined
 */
public record GatewayResult(String gatewayOrderId, boolean approved, long amountMinor, String currency,
		String reference, String errorMessage) {

	public static final String MKD = "807";

}
