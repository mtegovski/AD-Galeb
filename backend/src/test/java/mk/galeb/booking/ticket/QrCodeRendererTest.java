package mk.galeb.booking.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.SplittableRandom;

import mk.galeb.booking.TestProperties;
import org.junit.jupiter.api.Test;

class QrCodeRendererTest {

	QrCodeRenderer renderer = new QrCodeRenderer();

	@Test
	void encodesTheTokenSoAScannerReadsItBack() {
		String token = new TicketTokenSigner(TestProperties.defaults()).newToken();

		byte[] png = renderer.png(token);

		assertThat(png).startsWith(0x89, 'P', 'N', 'G');
		assertThat(QrDecoding.decode(png)).isEqualTo(token);
		assertThat(QrDecoding.decode(renderer.png(token, 600))).isEqualTo(token);
	}

	@Test
	void ticketNumbersAreTenCharactersWithoutLookAlikes() {
		SplittableRandom random = new SplittableRandom(1);
		for (int i = 0; i < 1000; i++) {
			assertThat(TicketNumbers.next(random)).matches("GL[2-9A-HJKMNP-Z]{8}");
		}
	}

}
