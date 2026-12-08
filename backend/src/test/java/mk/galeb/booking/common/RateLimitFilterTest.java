package mk.galeb.booking.common;

import static org.assertj.core.api.Assertions.assertThat;

import mk.galeb.booking.TestProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

class RateLimitFilterTest {

	RateLimitFilter filter = new RateLimitFilter(TestProperties.builder().rateLimit(2, 3).build(),
			JsonMapper.builder().build());

	MockHttpServletResponse send(String method, String path, String ip) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest(method, path);
		request.setRemoteAddr(ip);
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, new MockFilterChain());
		return response;
	}

	@Test
	void limitsOrdersPerAddress() throws Exception {
		assertThat(send("POST", "/orders", "203.0.113.1").getStatus()).isEqualTo(200);
		assertThat(send("POST", "/orders", "203.0.113.1").getStatus()).isEqualTo(200);

		MockHttpServletResponse limited = send("POST", "/orders", "203.0.113.1");
		assertThat(limited.getStatus()).isEqualTo(429);
		assertThat(limited.getHeader("Retry-After")).isNotBlank();
		assertThat(limited.getContentAsString()).contains("\"error\":\"RATE_LIMITED\"");

		// Another customer isn't affected
		assertThat(send("POST", "/orders", "203.0.113.2").getStatus()).isEqualTo(200);
	}

	@Test
	void ordersAndOtherRequestsHaveSeparateLimits() throws Exception {
		send("POST", "/orders", "203.0.113.3");
		send("POST", "/orders", "203.0.113.3");

		assertThat(send("GET", "/booking/options", "203.0.113.3").getStatus()).isEqualTo(200);
	}

	@Test
	void limitsOtherApiRequests() throws Exception {
		for (int i = 0; i < 3; i++) {
			assertThat(send("GET", "/booking/options", "203.0.113.4").getStatus()).isEqualTo(200);
		}
		assertThat(send("GET", "/booking/options", "203.0.113.4").getStatus()).isEqualTo(429);
	}

	@Test
	void leavesHealthChecksAndBankNotificationsAlone() throws Exception {
		for (int i = 0; i < 10; i++) {
			assertThat(send("GET", "/actuator/health", "203.0.113.5").getStatus()).isEqualTo(200);
			assertThat(send("POST", "/payments/notify", "203.0.113.5").getStatus()).isEqualTo(200);
		}
	}

	/** Anyone can post a "payment result", and each one is recorded */
	@Test
	void limitsPaymentReturnsLikeTheApi() throws Exception {
		for (int i = 0; i < 3; i++) {
			assertThat(send("POST", "/payments/return", "203.0.113.6").getStatus()).isEqualTo(200);
		}
		assertThat(send("POST", "/payments/return", "203.0.113.6").getStatus()).isEqualTo(429);
	}

}
