package mk.galeb.booking.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;

import mk.galeb.booking.TestProperties;
import mk.galeb.booking.common.SiteLocale;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ResponseEntity;

/** The customer is always sent on to a result page, even when the database is down. */
class PaymentReturnControllerTest {

	PaymentResults payments = mock(PaymentResults.class);

	PaymentReturnController controller = new PaymentReturnController(payments, TestProperties.defaults());

	@Test
	void redirectsToTheOrdersResultPageInItsLanguage() {
		when(payments.handleReturn(any())).thenReturn(Optional.of(new PaymentResults.ReturnedOrder("abc", SiteLocale.SR)));

		ResponseEntity<Void> response = controller.paymentReturn(Map.of());

		assertThat(response.getStatusCode().value()).isEqualTo(303);
		assertThat(response.getHeaders().getLocation()).hasToString("https://galeb.mk/sr/book/result?order=abc");
	}

	@Test
	void redirectsToTheErrorPageWhenTheDatabaseIsDown() {
		when(payments.handleReturn(any())).thenThrow(new DataAccessResourceFailureException("connection refused"));

		ResponseEntity<Void> response = controller.paymentReturn(Map.of("orderId", "GLB1"));

		assertThat(response.getStatusCode().value()).isEqualTo(303);
		assertThat(response.getHeaders().getLocation()).hasToString("https://galeb.mk/mk/book/result?error=payment");
	}

}
