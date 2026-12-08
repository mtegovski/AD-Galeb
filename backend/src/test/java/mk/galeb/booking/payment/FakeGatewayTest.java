package mk.galeb.booking.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

import mk.galeb.booking.TestProperties;
import mk.galeb.booking.common.SiteLocale;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class FakeGatewayTest {

	final FakeGateway gateway = new FakeGateway(TestProperties.defaults(), new MockEnvironment());

	final PaymentRequest request = new PaymentRequest("G-123", 7050, "Охрид → Белград", SiteLocale.MK,
			URI.create("https://api.galeb.mk/payments/return"), URI.create("https://api.galeb.mk/payments/return"));

	@Test
	void formGoesToTheFakePageWithAmountInDeni() {
		PaymentForm form = gateway.buildPaymentForm(request);

		assertThat(form.action()).isEqualTo(URI.create("https://api.galeb.mk/dev/fake-gateway"));
		assertThat(form.fields()).containsEntry("orderId", "G-123")
			.containsEntry("amount", "705000")
			.containsEntry("currency", "807")
			.containsKey("hash");
	}

	@Test
	void approvedResultIsVerified() {
		gateway.buildPaymentForm(request);
		GatewayResult result = gateway.verifyReturn(gateway.signedResult("G-123", "705000", "807", true));

		assertThat(result.approved()).isTrue();
		assertThat(result.amountMinor()).isEqualTo(705000);
		assertThat(result.reference()).isEqualTo("FAKE-G-123");
		assertThat(gateway.queryStatus("G-123").status()).isEqualTo(GatewayStatus.APPROVED);
	}

	@Test
	void declinedResultIsVerified() {
		GatewayResult result = gateway.verifyReturn(gateway.signedResult("G-123", "705000", "807", false));

		assertThat(result.approved()).isFalse();
		assertThat(gateway.queryStatus("G-123").status()).isEqualTo(GatewayStatus.DECLINED);
	}

	@Test
	void changedAmountIsRejected() {
		Map<String, String> tampered = new HashMap<>(gateway.signedResult("G-123", "705000", "807", true));
		tampered.put("amount", "100");

		assertThatExceptionOfType(InvalidGatewaySignatureException.class)
			.isThrownBy(() -> gateway.verifyReturn(tampered));
	}

	@Test
	void missingSignatureIsRejected() {
		Map<String, String> unsigned = new HashMap<>(gateway.signedResult("G-123", "705000", "807", true));
		unsigned.remove("hash");

		assertThatExceptionOfType(InvalidGatewaySignatureException.class)
			.isThrownBy(() -> gateway.verifyReturn(unsigned));
	}

	@Test
	void unknownOrderIsNotFound() {
		assertThat(gateway.queryStatus("nope").status()).isEqualTo(GatewayStatus.NOT_FOUND);
	}

	@Test
	void refusesToRunInProduction() {
		MockEnvironment prod = new MockEnvironment();
		prod.setActiveProfiles("prod");

		assertThatIllegalStateException().isThrownBy(() -> new FakeGateway(TestProperties.defaults(), prod));
	}

}
