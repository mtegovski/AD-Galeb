package mk.galeb.booking.staff;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

class LoginThrottleTest {

	final LoginThrottle throttle = new LoginThrottle();

	@Test
	void attemptsSentAllAtOnceGetNoMoreTriesThanOneAfterAnother() throws Exception {
		int attempts = 200;
		List<Callable<Boolean>> guesses = new ArrayList<>();
		for (int i = 0; i < attempts; i++) {
			guesses.add(() -> throttle.tryAttempt("driver", "203.0.113.7"));
		}
		long allowed;
		try (ExecutorService pool = Executors.newFixedThreadPool(32)) {
			allowed = 0;
			for (Future<Boolean> guess : pool.invokeAll(guesses)) {
				if (guess.get()) {
					allowed++;
				}
			}
		}
		assertThat(allowed).isEqualTo(LoginThrottle.MAX_PER_ACCOUNT);
	}

	@Test
	void oneAddressTriesOnlySoManyUsernames() {
		for (int i = 0; i < LoginThrottle.MAX_PER_ADDRESS; i++) {
			assertThat(throttle.tryAttempt("user" + i, "203.0.113.8")).isTrue();
		}
		assertThat(throttle.tryAttempt("someone.else", "203.0.113.8")).isFalse();
		assertThat(throttle.tryAttempt("someone.else", "203.0.113.9")).isTrue();
	}

	@Test
	void aCorrectPasswordTakesTheAttemptBack() {
		for (int i = 0; i < LoginThrottle.MAX_PER_ACCOUNT - 1; i++) {
			throttle.tryAttempt("driver", "203.0.113.10");
		}
		assertThat(throttle.tryAttempt("driver", "203.0.113.10")).isTrue();
		throttle.succeeded("driver", "203.0.113.10");
		for (int i = 0; i < LoginThrottle.MAX_PER_ACCOUNT; i++) {
			assertThat(throttle.tryAttempt("driver", "203.0.113.10")).isTrue();
		}
	}

	@Test
	void invalidUsernamesShareOneCount() {
		for (int i = 0; i < LoginThrottle.MAX_PER_ACCOUNT; i++) {
			assertThat(throttle.tryAttempt("bad\nname" + i, "203.0.113.11")).isTrue();
		}
		assertThat(throttle.tryAttempt("another\rbad one", "203.0.113.11")).isFalse();
		assertThat(throttle.tryAttempt("driver", "203.0.113.11")).isTrue();
	}

}
