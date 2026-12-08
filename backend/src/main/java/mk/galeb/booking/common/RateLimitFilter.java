package mk.galeb.booking.common;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import mk.galeb.booking.config.BookingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limits public API requests per client IP: a tight limit on placing orders (each one holds seats),
 * a looser one on everything else. Buckets live in memory (one instance), in a cache bounded in
 * size so many addresses can't exhaust memory.
 * <p>
 * Runs after Spring's forwarded-header filter, so the address is the client's as Caddy reports it.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

	private final BookingProperties.RateLimit limits;

	private final JsonMapper jsonMapper;

	private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
		.maximumSize(100_000)
		.expireAfterAccess(Duration.ofMinutes(30))
		.build();

	public RateLimitFilter(BookingProperties properties, JsonMapper jsonMapper) {
		this.limits = properties.rateLimit();
		this.jsonMapper = jsonMapper;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI();
		// The payment return comes through the customer's browser (once or twice per payment), so it
		// is limited like the API; a server-to-server notification from the bank would not be
		boolean publicApi = path.startsWith("/booking/") || path.startsWith("/orders") || path.startsWith("/tickets/")
				|| path.equals("/payments/return");
		return !publicApi || HttpMethod.OPTIONS.matches(request.getMethod());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		boolean placingOrder = HttpMethod.POST.matches(request.getMethod()) && request.getRequestURI().equals("/orders");
		String key = (placingOrder ? "orders:" : "api:") + request.getRemoteAddr();
		Bucket bucket = buckets.get(key, ignored -> placingOrder ? orderBucket() : apiBucket());

		ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
		if (probe.isConsumed()) {
			chain.doFilter(request, response);
			return;
		}

		long retryAfter = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));
		log.info("Rate limit reached for {}", key);
		response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
		response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		jsonMapper.writeValue(response.getWriter(),
				new ApiError("RATE_LIMITED", "Too many requests; try again in " + retryAfter + " s"));
	}

	private Bucket orderBucket() {
		return Bucket.builder()
			.addLimit(limit -> limit.capacity(limits.ordersPerTenMinutes())
				.refillGreedy(limits.ordersPerTenMinutes(), Duration.ofMinutes(10)))
			.build();
	}

	private Bucket apiBucket() {
		return Bucket.builder()
			.addLimit(limit -> limit.capacity(limits.requestsPerMinute())
				.refillGreedy(limits.requestsPerMinute(), Duration.ofMinutes(1)))
			.build();
	}

}
