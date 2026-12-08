package mk.galeb.booking.ticket;

import java.security.SecureRandom;
import java.util.random.RandomGenerator;

/**
 * Ticket numbers printed under the QR code, for staff to type in when scanning fails: "GL" and 8
 * letters and digits without look-alikes (no 0/O, 1/I/L), e.g. "GL7K3M9QX2".
 */
final class TicketNumbers {

	private static final char[] ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();

	private static final RandomGenerator RANDOM = new SecureRandom();

	private TicketNumbers() {
	}

	static String next() {
		return next(RANDOM);
	}

	static String next(RandomGenerator random) {
		StringBuilder number = new StringBuilder("GL");
		for (int i = 0; i < 8; i++) {
			number.append(ALPHABET[random.nextInt(ALPHABET.length)]);
		}
		return number.toString();
	}

}
