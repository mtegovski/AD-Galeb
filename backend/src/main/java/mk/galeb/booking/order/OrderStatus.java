package mk.galeb.booking.order;

/** See docs/online-booking.md §8. Stored by name. */
public enum OrderStatus {

	/** Seats held while the customer pays */
	PENDING,
	/** The bank approved; tickets not made yet */
	PAID,
	/** Tickets made */
	ISSUED,
	/** The bank declined */
	FAILED,
	/** The hold ran out and the bank never saw a payment */
	EXPIRED,
	CANCELLED,
	REFUNDED,
	/** Paid, but something doesn't add up (amount, no seats left…): the office decides */
	NEEDS_REVIEW,
	/**
	 * Paid, its departure was cancelled, and the passenger took a ticket for another departure at
	 * the ticket office instead of a refund: the money stays, the online tickets are void
	 */
	REBOOKED,
	/**
	 * The passenger cancelled online before the deadline: the tickets are void and the seats free,
	 * and the office still has to refund the amount due (the price less the fee) in the bank's
	 * portal, then mark it REFUNDED
	 */
	REFUND_DUE

}
