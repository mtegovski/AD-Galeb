package mk.galeb.booking.payment;

import java.util.Map;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The fake bank's payment page, for trying the whole purchase by hand: shows the order and posts
 * an approved or declined result back, signed like the real bank's. Exists only with the fake
 * gateway, never in production.
 */
@Controller
@ConditionalOnProperty(name = "booking.gateway.type", havingValue = "fake")
class FakeGatewayPageController {

	private final FakeGateway gateway;

	FakeGatewayPageController(FakeGateway gateway) {
		this.gateway = gateway;
	}

	@PostMapping(path = FakeGateway.PAGE_PATH, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
	String page(@RequestParam Map<String, String> fields, Model model, HttpServletResponse response) {
		if (!gateway.isSigned(fields)) {
			response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
			model.addAttribute("error", "The payment form's signature is wrong.");
			return "dev/fake-gateway";
		}
		String orderId = fields.get("orderId");
		String amount = fields.get("amount");
		String currency = fields.get("currency");
		model.addAttribute("description", fields.get("description"));
		model.addAttribute("amountMkd", Long.parseLong(amount) / 100);
		model.addAttribute("orderId", orderId);
		model.addAttribute("okUrl", fields.get("okUrl"));
		model.addAttribute("failUrl", fields.get("failUrl"));
		model.addAttribute("approve", gateway.signedResult(orderId, amount, currency, true));
		model.addAttribute("decline", gateway.signedResult(orderId, amount, currency, false));
		return "dev/fake-gateway";
	}

}
