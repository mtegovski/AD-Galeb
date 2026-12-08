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
 * Stands in for the bank while developing: its "payment page" ({@code /dev/fake-gateway},
 * {@link FakeGatewayPageController}) lets you approve or decline, and it signs and checks results
 * with HMAC-SHA256 like a real gateway. Refuses to start in the prod profile.
 */
@Component
@ConditionalOnProperty(name = "booking.gateway.type", havingValue = "fake")
public class FakeGateway implements PaymentGateway {

	static final String PAGE_PATH = "/dev/fake-gateway";

	private static final String DEFAULT_SECRET = "fake-gateway-dev-secret";

	private final URI pageUrl;

	private final byte[] secret;

	/** What this fake bank knows about each order, for {@link #queryStatus} (lost on restart) */
	private final Map<String, GatewayStatusReport> statuses = new ConcurrentHashMap<>();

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
		statuses.put(request.gatewayOrderId(), GatewayStatusReport.of(GatewayStatus.PENDING));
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
		if (!isSigned(params)) {
			throw new InvalidGatewaySignatureException("Fake gateway result has a wrong signature");
		}
		boolean approved = "APPROVED".equals(params.get("result"));
		String orderId = params.get("orderId");
		long amount = Long.parseLong(params.get("amount"));
		settle(orderId, amount, params.get("currency"), approved);
		return new GatewayResult(orderId, approved, amount, params.get("currency"), params.get("reference"),
				approved ? null : "Declined on the fake payment page");
	}

	/**
	 * Records the bank's decision without a return reaching us, as when the customer pays and
	 * closes the tab: only the status check finds out.
	 */
	public void settle(String orderId, long amountMinor, String currency, boolean approved) {
		statuses.put(orderId, approved
				? new GatewayStatusReport(GatewayStatus.APPROVED, amountMinor, currency, "FAKE-" + orderId)
				: GatewayStatusReport.of(GatewayStatus.DECLINED));
	}

	@Override
	public GatewayStatusReport queryStatus(String gatewayOrderId) {
		return statuses.getOrDefault(gatewayOrderId, GatewayStatusReport.of(GatewayStatus.NOT_FOUND));
	}

	/** Whether the fields carry this fake bank's signature */
	boolean isSigned(Map<String, String> fields) {
		String hash = fields.get("hash");
		return hash != null && MessageDigest.isEqual(hash.getBytes(StandardCharsets.UTF_8),
				sign(fields).getBytes(StandardCharsets.UTF_8));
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
