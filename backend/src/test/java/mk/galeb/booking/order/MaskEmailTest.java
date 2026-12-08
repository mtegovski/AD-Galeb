package mk.galeb.booking.order;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MaskEmailTest {

	@ParameterizedTest
	@CsvSource({
			"customer@example.com, c••••••r@example.com",
			"ana@galeb.mk,         a•a@galeb.mk",
			"ab@x.mk,              a•@x.mk",
			"a@x.mk,               a•@x.mk",
			"not-an-email,         •••" })
	void keepsFirstAndLastLetterAndDomain(String email, String masked) {
		assertThat(OrderQueryController.maskEmail(email)).isEqualTo(masked);
	}

}
