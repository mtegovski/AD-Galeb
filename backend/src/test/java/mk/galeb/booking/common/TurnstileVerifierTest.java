package mk.galeb.booking.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;

import mk.galeb.booking.TestProperties;
import mk.galeb.booking.config.BookingProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class TurnstileVerifierTest {

	static final String VERIFY_URL = "https://challenges.cloudflare.com/turnstile/v0/siteverify";

	MockRestServiceServer server;

	TurnstileVerifier verifier;

	@BeforeEach
	void setUp() {
		BookingProperties defaults = TestProperties.defaults();
		BookingProperties enabled = new BookingProperties(defaults.publicSiteUrl(), defaults.publicApiUrl(),
				defaults.corsAllowedOrigins(), defaults.defaultQuota(), defaults.salesCutoff(),
				defaults.bookingWindowDays(), defaults.holdTime(), defaults.maxTicketsPerOrder(),
				defaults.returnValidityDays(), defaults.childDiscount(), defaults.childRounding(),
				defaults.closedDates(), defaults.serviceUntil(), defaults.mailFrom(), defaults.officeAlertEmail(),
				defaults.gateway(), new BookingProperties.Turnstile(true, "s3cret", URI.create(VERIFY_URL)),
				defaults.rateLimit());
		RestClient.Builder builder = RestClient.builder();
		server = MockRestServiceServer.bindTo(builder).build();
		verifier = new TurnstileVerifier(enabled, builder);
	}

	@Test
	void acceptsATokenCloudflareConfirms() {
		server.expect(requestTo(VERIFY_URL))
			.andExpect(method(HttpMethod.POST))
			.andExpect(content().formDataContains(java.util.Map.of("secret", "s3cret", "response", "tok",
					"remoteip", "203.0.113.7")))
			.andRespond(withSuccess("{\"success\":true,\"hostname\":\"galeb.mk\"}", MediaType.APPLICATION_JSON));

		assertThat(verifier.verify("tok", "203.0.113.7")).isTrue();
		server.verify();
	}

	@Test
	void refusesATokenCloudflareRejects() {
		server.expect(requestTo(VERIFY_URL))
			.andRespond(withSuccess("{\"success\":false,\"error-codes\":[\"timeout-or-duplicate\"]}",
					MediaType.APPLICATION_JSON));

		assertThat(verifier.verify("tok", "203.0.113.7")).isFalse();
	}

	@Test
	void refusesWhenCloudflareFails() {
		server.expect(requestTo(VERIFY_URL)).andRespond(withServerError());

		assertThat(verifier.verify("tok", "203.0.113.7")).isFalse();
	}

	@Test
	void refusesAMissingTokenWithoutAsking() {
		assertThat(verifier.verify(" ", "203.0.113.7")).isFalse();
		server.verify();
	}

	@Test
	void passesEverythingWhenDisabled() {
		TurnstileVerifier disabled = new TurnstileVerifier(TestProperties.defaults(), RestClient.builder());

		assertThat(disabled.verify(null, null)).isTrue();
	}

}
