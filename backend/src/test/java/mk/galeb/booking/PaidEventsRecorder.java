package mk.galeb.booking;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import mk.galeb.booking.order.OrderPaid;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.event.EventListener;

/**
 * Records {@link OrderPaid} events from any thread, so tests can count status changes. Imported by
 * every database test class (with {@link TestcontainersConfiguration}) so they share one context.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PaidEventsRecorder {

	private final List<OrderPaid> events = new CopyOnWriteArrayList<>();

	@EventListener
	void on(OrderPaid event) {
		events.add(event);
	}

	public List<OrderPaid> events() {
		return List.copyOf(events);
	}

	public long countFor(String publicId) {
		return events.stream().filter(e -> e.publicId().equals(publicId)).count();
	}

	public void clear() {
		events.clear();
	}

}
