package mk.galeb.booking.payment;

/** An order's state as the bank reports it. */
public enum GatewayStatus {

	APPROVED, DECLINED,
	/** The customer is still on the bank's page, or the bank hasn't settled the result yet */
	PENDING,
	/** The bank has no payment for this order (the customer never reached the bank's page) */
	NOT_FOUND

}
