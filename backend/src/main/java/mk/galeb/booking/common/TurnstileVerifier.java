package mk.galeb.booking.common;

import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import mk.galeb.booking.config.BookingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cloudflare Turnstile's server-side check. Fails closed: if Cloudflare can't be reached, the order
 * is refused rather than letting bots hold seats. Always passes when disabled (development, tests).
 */
@Component
class TurnstileVerifier implements CaptchaVerifier {

	private static final Logger log = LoggerFactory.getLogger(TurnstileVerifier.class);

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private final BookingProperties.Turnstile settings;

	private final RestClient restClient;

	@Autowired
	TurnstileVerifier(BookingProperties properties) {
		this(properties, RestClient.builder().requestFactory(requestFactory()));
	}

	TurnstileVerifier(BookingProperties properties, RestClient.Builder restClient) {
		this.settings = properties.turnstile();
		this.restClient = restClient.build();
	}

	@Override
	public boolean verify(String token, String remoteIp) {
		if (!settings.enabled()) {
			return true;
		}
		if (!StringUtils.hasText(token)) {
			return false;
		}
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("secret", settings.secret());
		form.add("response", token);
		if (StringUtils.hasText(remoteIp)) {
			form.add("remoteip", remoteIp);
		}
		try {
			SiteverifyResponse response = restClient.post()
				.uri(settings.verifyUrl())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form)
				.retrieve()
				.body(SiteverifyResponse.class);
			if (response == null || !response.success()) {
				log.info("Turnstile rejected a token: {}", response == null ? "empty answer" : response.errorCodes());
				return false;
			}
			return true;
		}
		catch (RestClientException e) {
			log.error("Turnstile check failed", e);
			return false;
		}
	}

	private static SimpleClientHttpRequestFactory requestFactory() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(TIMEOUT);
		factory.setReadTimeout(TIMEOUT);
		return factory;
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record SiteverifyResponse(boolean success, @JsonProperty("error-codes") List<String> errorCodes) {
	}

}
