package mk.galeb.booking.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import mk.galeb.booking.TestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class OfficeAlertsTest {

	JavaMailSender mailSender = mock(JavaMailSender.class);

	MutableClock clock = new MutableClock(Instant.parse("2026-12-08T12:00:00Z"));

	OfficeAlerts alerts = new OfficeAlerts(mailSender, TestProperties.defaults(), clock);

	@AfterEach
	void stop() {
		alerts.shutdown();
	}

	@Test
	void sendsAReviewAlertToTheOffice() {
		alerts.orderNeedsReview("abc", "R1-0530 on 2026-12-15", 950, "x@example.com", "070", "GLB1", "REF1",
				"No seats left");

		ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(mailSender, timeout(2000)).send(message.capture());
		assertThat(message.getValue().getTo()).containsExactly("info@galeb.mk");
		assertThat(message.getValue().getSubject()).contains("abc");
		assertThat(message.getValue().getText()).contains("No seats left").contains("REF1").contains("950 MKD");
	}

	@Test
	void repeatsAFailingReconciliationAlertAtMostHourly() {
		alerts.reconciliationFailed(1, 3);
		clock.advanceMinutes(59);
		alerts.reconciliationFailed(2, 3);
		clock.advanceMinutes(2);
		alerts.reconciliationFailed(3, 3);

		verify(mailSender, timeout(2000).times(2)).send(org.mockito.ArgumentMatchers.any(SimpleMailMessage.class));
	}

	@Test
	void failingTicketEmailsAlertAtMostHourly() {
		alerts.ticketEmailsFailing(4, "AuthenticationFailedException: 535");
		alerts.ticketEmailsFailing(5, "AuthenticationFailedException: 535");

		ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(mailSender, timeout(2000).times(1)).send(message.capture());
		assertThat(message.getValue().getSubject()).contains("ticket emails are failing");
		assertThat(message.getValue().getText()).contains("4 different ticket emails", "535");
	}

	@Test
	void aMailFailureIsOnlyLogged() {
		org.mockito.Mockito.doThrow(new MailSendException("down")).when(mailSender)
			.send(org.mockito.ArgumentMatchers.any(SimpleMailMessage.class));

		alerts.orderNeedsReview("abc", "trip", 950, "x@example.com", "070", "GLB1", null, "reason");

		verify(mailSender, timeout(2000).times(1)).send(org.mockito.ArgumentMatchers.any(SimpleMailMessage.class));
	}

	/** A clock the test moves forward */
	static final class MutableClock extends Clock {

		private Instant now;

		MutableClock(Instant start) {
			this.now = start;
		}

		void advanceMinutes(long minutes) {
			now = now.plusSeconds(minutes * 60);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}

	}

}
