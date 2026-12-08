package mk.galeb.booking.payment;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import mk.galeb.booking.config.BookingProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Stands in for the bank while developing: its "payment page" ({@code /dev/fake-gateway}, added
 * with the payment return in phase 3) lets you approve or decline, and it signs and checks results
 * with HMAC-SHA256 like a real gateway. Refuses to start in the prod profile.
 */
@Component
@ConditionalOnProperty(name = "booking.gateway.type", havingValue = "fake")
public class FakeGateway implements PaymentGateway {

	static final String PAGE_PATH = "/dev/fake-gateway";

	private static final String DEFAULT_SECRET = "fake-gateway-dev-secret";

	private final URI pageUrl;

	private final byte[] secret;

	/** Results this fake bank has "seen", for {@link #queryStatus} */
	private final Map<String, GatewayStatus> statuses = new ConcurrentHashMap<>();

	public FakeGateway(BookingProperties properties, Environment environment) {
		if (environment.acceptsProfiles(Profiles.of("prod"))) {
			throw new IllegalStateException("The fake payment gateway must not run in production");
		}
		this.pageUrl = properties.publicApiUrl().resolve(PAGE_PATH);
		String configured = properties.gateway().secret();
		this.secret = (StringUtils.hasText(configured) ? configured : DEFAULT_SECRET).getBytes(StandardCharsets.UTF_8);
	}

	@Override
	public PaymentForm buildPaymentForm(PaymentRequest request) {
		Map<String, String> fields = new HashMap<>();
		fields.put("orderId", request.gatewayOrderId());
		fields.put("amount", Long.toString(request.amountMkd() * 100));
		fields.put("currency", GatewayResult.MKD);
		fields.put("description", request.description());
		fields.put("lang", request.locale().code());
		fields.put("okUrl", request.okUrl().toString());
		fields.put("failUrl", request.failUrl().toString());
		fields.put("hash", sign(fields));
		statuses.put(request.gatewayOrderId(), GatewayStatus.PENDING);
		return new PaymentForm(pageUrl, fields);
	}

	/**
	 * The fake page's result for an order, signed as the bank would sign it: the fields the
	 * browser posts back to the OK or fail URL.
	 */
	public Map<String, String> signedResult(String orderId, String amount, String currency, boolean approved) {
		Map<String, String> fields = new HashMap<>();
		fields.put("orderId", orderId);
		fields.put("amount", amount);
		fields.put("currency", currency);
		fields.put("result", approved ? "APPROVED" : "DECLINED");
		if (approved) {
			fields.put("reference", "FAKE-" + orderId);
		}
		fields.put("hash", sign(fields));
		return fields;
	}

	@Override
	public GatewayResult verifyReturn(Map<String, String> params) {
		String hash = params.get("hash");
		if (hash == null || !MessageDigest.isEqual(hash.getBytes(StandardCharsets.UTF_8),
				sign(params).getBytes(StandardCharsets.UTF_8))) {
			throw new InvalidGatewaySignatureException("Fake gateway result has a wrong signature");
		}
		boolean approved = "APPROVED".equals(params.get("result"));
		String orderId = params.get("orderId");
		statuses.put(orderId, approved ? GatewayStatus.APPROVED : GatewayStatus.DECLINED);
		return new GatewayResult(orderId, approved, Long.parseLong(params.get("amount")), params.get("currency"),
				params.get("reference"), approved ? null : "Declined on the fake payment page");
	}

	@Override
	public GatewayStatus queryStatus(String gatewayOrderId) {
		return statuses.getOrDefault(gatewayOrderId, GatewayStatus.NOT_FOUND);
	}

	/** HMAC-SHA256 over all fields except "hash", sorted by name, as "name=value" lines */
	String sign(Map<String, String> fields) {
		StringBuilder data = new StringBuilder();
		new TreeMap<>(fields).forEach((name, value) -> {
			if (!name.equals("hash")) {
				data.append(name).append('=').append(value).append('\n');
			}
		});
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret, "HmacSHA256"));
			return HexFormat.of().formatHex(mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException | InvalidKeyException e) {
			throw new IllegalStateException("HmacSHA256 unavailable", e);
		}
	}

}
