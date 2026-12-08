package mk.galeb.booking.payment;

/**
 * The bank's answer about one order, from its status API.
 *
 * @param amountMinor amount charged in deni (denars × 100), when approved
 * @param currency    ISO 4217 numeric code, when approved
 * @param reference   the bank's transaction reference, when approved: the office refunds by it
 */
public record GatewayStatusReport(GatewayStatus status, Long amountMinor, String currency, String reference) {

	public static GatewayStatusReport of(GatewayStatus status) {
		return new GatewayStatusReport(status, null, null, null);
	}

}
