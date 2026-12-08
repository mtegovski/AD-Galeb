package mk.galeb.booking;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.awaitility.Awaitility;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Keeps the emails the app sends instead of sending them, and can make sends to an address fail.
 * Imported by every database test class (with {@link TestcontainersConfiguration} and
 * {@link PaidEventsRecorder}) so they share one context.
 */
@TestConfiguration(proxyBeanMethods = false)
public class CapturedMail {

	@Bean
	Outbox javaMailSender() {
		return new Outbox();
	}

	/** Replaces Spring Boot's mail sender; messages are built as for real, then kept */
	public static class Outbox extends JavaMailSenderImpl {

		private final List<MimeMessage> sent = new CopyOnWriteArrayList<>();

		private final Map<String, AtomicInteger> failures = new ConcurrentHashMap<>();

		@Override
		protected void doSend(MimeMessage[] messages, Object[] originalMessages) {
			for (MimeMessage message : messages) {
				try {
					for (Address to : message.getRecipients(Message.RecipientType.TO)) {
						AtomicInteger left = failures.get(to.toString());
						if (left != null && left.getAndDecrement() > 0) {
							throw new MailSendException("Simulated failure for " + to);
						}
					}
					// What the real transport does before sending: sets the MIME headers
					message.saveChanges();
				}
				catch (MessagingException e) {
					throw new MailPreparationException(e);
				}
				sent.add(message);
			}
		}

		/** The next {@code times} sends to {@code address} fail */
		public void failFor(String address, int times) {
			failures.put(address, new AtomicInteger(times));
		}

		public List<MimeMessage> to(String address) {
			return sent.stream().filter(message -> {
				try {
					for (Address to : message.getRecipients(Message.RecipientType.TO)) {
						if (to.toString().equals(address)) {
							return true;
						}
					}
					return false;
				}
				catch (MessagingException e) {
					throw new IllegalStateException(e);
				}
			}).toList();
		}

		/** Waits for {@code count} messages to {@code address} (some are sent in the background) */
		public List<MimeMessage> awaitTo(String address, int count) {
			Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> to(address).size() >= count);
			return to(address);
		}

		public void clear() {
			sent.clear();
			failures.clear();
		}

	}

}
