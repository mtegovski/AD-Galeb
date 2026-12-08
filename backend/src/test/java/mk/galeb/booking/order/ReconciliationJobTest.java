package mk.galeb.booking.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import mk.galeb.booking.TestProperties;
import mk.galeb.booking.common.OfficeAlerts;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.payment.PaymentGateway;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

/** What the status check does when the bank can't be asked: nothing to the orders, one alert. */
class ReconciliationJobTest {

	static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

	PaymentGateway gateway = mock(PaymentGateway.class);

	OrderRepository orders = mock(OrderRepository.class);

	PaymentResults payments = mock(PaymentResults.class);

	OfficeAlerts alerts = mock(OfficeAlerts.class);

	ReconciliationJob job = new ReconciliationJob(gateway, orders, payments, alerts, TestProperties.defaults(),
			Clock.fixed(NOW, ZoneOffset.UTC));

	static OrderRepository.OrderRow pendingOrder(int createdMinutesAgo) {
		LocalDateTime now = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);
		return new OrderRepository.OrderRow(1, "public-id", "R1-0530", "R1", "SKP", LocalDate.of(2026, 12, 15),
				"05:30", "x@example.com", "070000000", SiteLocale.MK, 950, OrderStatus.PENDING, null, "GLB1", null,
				now.minusMinutes(createdMinutesAgo - 15), now.minusMinutes(createdMinutesAgo), null, 1);
	}

	@Test
	void anUnreachableBankLeavesOrdersPendingAndAlertsTheOffice() {
		when(orders.pendingCreatedBefore(any(), anyInt())).thenReturn(List.of(pendingOrder(90), pendingOrder(30)));
		when(gateway.queryStatus("GLB1")).thenThrow(new ResourceAccessException("connect timed out"));

		ReconciliationJob.Summary summary = job.reconcile();

		assertThat(summary.failed).isEqualTo(2);
		verifyNoInteractions(payments);
		verify(alerts).reconciliationFailed(2, 2);
	}

	@Test
	void asksOnlyAboutOrdersOlderThanTheCheckDelay() {
		when(orders.pendingCreatedBefore(any(), anyInt())).thenReturn(List.of());

		job.reconcile();

		verify(orders).pendingCreatedBefore(LocalDateTime.of(2026, 12, 8, 11, 50), 50);
		verifyNoInteractions(gateway, alerts);
	}

}
