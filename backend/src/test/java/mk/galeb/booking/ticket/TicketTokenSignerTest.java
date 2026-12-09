package mk.galeb.booking.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.List;

import mk.galeb.booking.TestProperties;
import mk.galeb.booking.config.BookingProperties;
import org.junit.jupiter.api.Test;

class TicketTokenSignerTest {

	TicketTokenSigner signer = new TicketTokenSigner(TestProperties.defaults());

	@Test
	void makesTokensItAccepts() {
		String token = signer.newToken();

		assertThat(token).matches("G1\\.[A-Za-z0-9_-]{22}\\.[A-Za-z0-9_-]{86}").hasSize(112);
		assertThat(signer.isGenuine(token)).isTrue();
		assertThat(signer.newToken()).isNotEqualTo(token);
	}

	/** The format the offline scanner reproduces: Ed25519 over the ASCII text before the second dot */
	@Test
	void signsTheTextBeforeTheSecondDot() throws Exception {
		String token = signer.newToken();
		int dot = token.lastIndexOf('.');

		Signature check = Signature.getInstance("Ed25519");
		check.initVerify(java.security.KeyFactory.getInstance("Ed25519")
			.generatePublic(new java.security.spec.X509EncodedKeySpec(
					Base64.getDecoder().decode(TestProperties.TEST_PUBLIC_KEY))));
		check.update(token.substring(0, dot).getBytes(StandardCharsets.US_ASCII));

		assertThat(check.verify(Base64.getUrlDecoder().decode(token.substring(dot + 1)))).isTrue();
	}

	@Test
	void refusesChangedAndMalformedTokens() {
		String token = signer.newToken();
		char last = token.charAt(30);
		String changed = token.substring(0, 30) + (last == 'A' ? 'B' : 'A') + token.substring(31);

		assertThat(signer.isGenuine(changed)).isFalse();
		assertThat(signer.isGenuine(token.replace("G1.", "G2."))).isFalse();
		assertThat(signer.isGenuine(token + "A")).isFalse();
		assertThat(signer.isGenuine(token.substring(0, 111) + "!")).isFalse();
		assertThat(signer.isGenuine("")).isFalse();
		assertThat(signer.isGenuine(null)).isFalse();
	}

	/** The unused bits of the last character must be zero: one ticket, one token */
	@Test
	void refusesAnotherSpellingOfTheSameToken() {
		String token = signer.newToken();
		String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
		// The signature's last character holds 2 bits; adding 1 to it sets an unused one
		char last = token.charAt(token.length() - 1);
		String sameSignature = token.substring(0, token.length() - 1) + alphabet.charAt(alphabet.indexOf(last) + 1);
		// The id's last character likewise
		int idEnd = TicketTokenSigner.PREFIX.length() + 21;
		char idLast = token.charAt(idEnd);
		String sameId = token.substring(0, idEnd) + alphabet.charAt(alphabet.indexOf(idLast) + 1)
				+ token.substring(idEnd + 1);

		assertThat(java.util.Arrays.equals(Base64.getUrlDecoder().decode(sameSignature.substring(26)),
				Base64.getUrlDecoder().decode(token.substring(26)))).isTrue();
		assertThat(signer.isGenuine(sameSignature)).isFalse();
		assertThat(signer.isGenuine(sameId)).isFalse();
	}

	@Test
	void refusesTokensOfAnotherKey() throws Exception {
		TicketTokenSigner other = new TicketTokenSigner(properties(newKeyPair(), List.of()));

		assertThat(signer.isGenuine(other.newToken())).isFalse();
	}

	/** While the signing key is replaced, tickets made with the old key stay valid */
	@Test
	void acceptsTokensOfAnOldKeyStillListed() throws Exception {
		KeyPair next = newKeyPair();
		TicketTokenSigner rotated = new TicketTokenSigner(properties(next, List.of(TestProperties.TEST_PUBLIC_KEY)));

		assertThat(rotated.isGenuine(signer.newToken())).isTrue();
		assertThat(rotated.isGenuine(rotated.newToken())).isTrue();
		assertThat(signer.isGenuine(rotated.newToken())).isFalse();
	}

	@Test
	void refusesToStartWhenTheSigningKeysPublicKeyIsMissing() throws Exception {
		KeyPair pair = newKeyPair();
		BookingProperties mismatched = TestProperties.builder()
			.tickets(base64(pair.getPrivate().getEncoded()), List.of(TestProperties.TEST_PUBLIC_KEY))
			.build();

		assertThatThrownBy(() -> new TicketTokenSigner(mismatched)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("public-keys");
	}

	@Test
	void refusesAKeyThatIsNotEd25519() {
		BookingProperties broken = TestProperties.builder()
			.tickets("bm90IGEga2V5", List.of(TestProperties.TEST_PUBLIC_KEY))
			.build();

		assertThatThrownBy(() -> new TicketTokenSigner(broken)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("signing-key");
	}

	static KeyPair newKeyPair() throws Exception {
		return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
	}

	static BookingProperties properties(KeyPair pair, List<String> otherPublicKeys) {
		List<String> publicKeys = new java.util.ArrayList<>(otherPublicKeys);
		publicKeys.add(base64(pair.getPublic().getEncoded()));
		return TestProperties.builder().tickets(base64(pair.getPrivate().getEncoded()), publicKeys).build();
	}

	static String base64(byte[] bytes) {
		return Base64.getEncoder().encodeToString(bytes);
	}

}
