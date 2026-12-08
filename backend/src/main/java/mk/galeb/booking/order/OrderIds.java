package mk.galeb.booking.order;

import java.security.SecureRandom;
import java.util.Base64;

/** Random, unguessable order identifiers. */
final class OrderIds {

	private static final SecureRandom RANDOM = new SecureRandom();

	/** Letters and digits without look-alikes (no 0/O, 1/I/L), safe for any bank's order id field */
	private static final char[] GATEWAY_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();

	private OrderIds() {
	}

	/** 128 random bits, base64url without padding: 22 characters, the customer's key to the order */
	static String publicId() {
		byte[] bytes = new byte[16];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/** "GLB" and 17 random letters and digits: the order's id at the bank, one per payment attempt */
	static String gatewayOrderId() {
		StringBuilder id = new StringBuilder("GLB");
		for (int i = 0; i < 17; i++) {
			id.append(GATEWAY_ALPHABET[RANDOM.nextInt(GATEWAY_ALPHABET.length)]);
		}
		return id.toString();
	}

}
