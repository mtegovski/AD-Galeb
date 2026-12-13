package mk.galeb.booking.ticket;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;

import mk.galeb.booking.config.BookingProperties;
import org.springframework.stereotype.Component;

/**
 * Makes and checks the tokens in the tickets' QR codes (docs/online-booking.md §11):
 *
 * <pre>
 * G1.&lt;base64url(16 random bytes)&gt;.&lt;base64url(Ed25519 signature)&gt;
 * </pre>
 *
 * The signature covers the ASCII bytes of {@code "G1." + base64url(id)}: everything before the
 * second dot. base64url is without padding. A scanner with only the public key can check a ticket
 * offline but can't make one. Tokens carry no personal data.
 */
@Component
public class TicketTokenSigner {

	static final String PREFIX = "G1.";

	private static final int ID_BYTES = 16;

	/** base64url length of the id and of an Ed25519 signature (64 bytes) */
	private static final int ID_CHARS = 22;

	private static final int SIGNATURE_CHARS = 86;

	private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

	private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

	private final SecureRandom random = new SecureRandom();

	private final PrivateKey signingKey;

	private final List<PublicKey> publicKeys;

	private final List<String> publicKeysSpki;

	public TicketTokenSigner(BookingProperties properties) {
		try {
			KeyFactory keys = KeyFactory.getInstance("Ed25519");
			this.signingKey = keys
				.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(properties.tickets().signingKey())));
			this.publicKeys = properties.tickets()
				.publicKeys()
				.stream()
				.map(key -> {
					try {
						return keys.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(key.strip())));
					}
					catch (GeneralSecurityException e) {
						throw new IllegalStateException("booking.tickets.public-keys has an invalid key", e);
					}
				})
				.toList();
			this.publicKeysSpki = publicKeys.stream()
				.map(key -> Base64.getEncoder().encodeToString(key.getEncoded()))
				.toList();
		}
		catch (GeneralSecurityException | IllegalArgumentException e) {
			throw new IllegalStateException("booking.tickets.signing-key is not a base64 PKCS#8 Ed25519 key", e);
		}
		// Tickets the scanner would reject must never be issued
		if (!isGenuine(newToken())) {
			throw new IllegalStateException(
					"booking.tickets.public-keys doesn't include the public key of booking.tickets.signing-key");
		}
	}

	/**
	 * The accepted public keys, base64 X.509 SubjectPublicKeyInfo: what the scanner page needs to
	 * check tickets without a connection. They can't make tickets.
	 */
	public List<String> publicKeysSpki() {
		return publicKeysSpki;
	}

	/** A new token for a ticket, about 112 characters */
	public String newToken() {
		byte[] id = new byte[ID_BYTES];
		random.nextBytes(id);
		String signed = PREFIX + ENCODER.encodeToString(id);
		return signed + "." + ENCODER.encodeToString(sign(signed.getBytes(StandardCharsets.US_ASCII)));
	}

	/** Whether the token was made with one of the accepted keys; never throws */
	public boolean isGenuine(String token) {
		if (token == null || !token.startsWith(PREFIX)
				|| token.length() != PREFIX.length() + ID_CHARS + 1 + SIGNATURE_CHARS) {
			return false;
		}
		int dot = PREFIX.length() + ID_CHARS;
		if (token.charAt(dot) != '.') {
			return false;
		}
		byte[] signature;
		try {
			signature = DECODER.decode(token.substring(dot + 1));
			byte[] id = DECODER.decode(token.substring(PREFIX.length(), dot));
			// The last character of each part has unused bits the decoder ignores; only the one
			// spelling we issue is accepted, so a ticket has exactly one token
			String canonical = PREFIX + ENCODER.encodeToString(id) + "." + ENCODER.encodeToString(signature);
			if (!canonical.equals(token)) {
				return false;
			}
		}
		catch (IllegalArgumentException notBase64) {
			return false;
		}
		byte[] signed = token.substring(0, dot).getBytes(StandardCharsets.US_ASCII);
		for (PublicKey key : publicKeys) {
			if (verify(key, signed, signature)) {
				return true;
			}
		}
		return false;
	}

	private byte[] sign(byte[] data) {
		try {
			Signature signature = Signature.getInstance("Ed25519");
			signature.initSign(signingKey);
			signature.update(data);
			return signature.sign();
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("Could not sign a ticket", e);
		}
	}

	private static boolean verify(PublicKey key, byte[] data, byte[] signatureBytes) {
		try {
			Signature signature = Signature.getInstance("Ed25519");
			signature.initVerify(key);
			signature.update(data);
			return signature.verify(signatureBytes);
		}
		catch (GeneralSecurityException e) {
			return false;
		}
	}

}
