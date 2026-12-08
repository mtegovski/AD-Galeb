package mk.galeb.booking.payment;

/** A payment result whose signature is missing or doesn't match: never trusted. */
public class InvalidGatewaySignatureException extends RuntimeException {

	public InvalidGatewaySignatureException(String message) {
		super(message);
	}

}
