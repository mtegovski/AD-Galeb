package mk.galeb.booking.order;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrderController {

	private final OrderService service;

	OrderController(OrderService service) {
		this.service = service;
	}

	/** Creates an order, holds its seats and returns the bank's payment form */
	@PostMapping("/orders")
	ResponseEntity<CreatedOrder> create(@Valid @RequestBody CreateOrderRequest request, HttpServletRequest http) {
		// The client's address: Caddy's X-Forwarded-For, applied by the forwarded-header filter
		CreatedOrder order = service.create(request, http.getRemoteAddr());
		return ResponseEntity.created(URI.create("/orders/" + order.orderId())).body(order);
	}

}
