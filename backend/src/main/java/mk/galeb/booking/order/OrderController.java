package mk.galeb.booking.order;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrderController {

	private final OrderService service;

	private final SelfCancellation cancellations;

	OrderController(OrderService service, SelfCancellation cancellations) {
		this.service = service;
		this.cancellations = cancellations;
	}

	/** @param confirmed the passenger ticked that they cancel every ticket of the booking */
	record CancelRequest(@AssertTrue boolean confirmed) {
	}

	/** The passenger cancels the booking; the office refunds it in the bank's portal */
	@PostMapping("/orders/{publicId}/cancel")
	ResponseEntity<Void> cancel(@PathVariable String publicId, @Valid @RequestBody CancelRequest request) {
		cancellations.cancel(publicId);
		return ResponseEntity.noContent().build();
	}

	/** Creates an order, holds its seats and returns the bank's payment form */
	@PostMapping("/orders")
	ResponseEntity<CreatedOrder> create(@Valid @RequestBody CreateOrderRequest request, HttpServletRequest http) {
		// The client's address: Caddy's X-Forwarded-For, applied by the forwarded-header filter
		CreatedOrder order = service.create(request, http.getRemoteAddr());
		return ResponseEntity.created(URI.create("/orders/" + order.orderId())).body(order);
	}

}
