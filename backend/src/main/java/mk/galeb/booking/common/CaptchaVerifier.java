package mk.galeb.booking.common;

/** Tells people from bots before seats are held for them. */
public interface CaptchaVerifier {

	/**
	 * @param token    the token the checkout page got from the widget (may be null)
	 * @param remoteIp the customer's IP address
	 * @return whether the token is valid; false also when the check itself fails
	 */
	boolean verify(String token, String remoteIp);

}
