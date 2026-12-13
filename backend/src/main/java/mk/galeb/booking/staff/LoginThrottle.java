package mk.galeb.booking.staff;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

/**
 * Stops password guessing at the staff sign-in. Failures are counted per username and address
 * together, so someone elsewhere can't lock a driver out before a shift, and per address alone,
 * so one address can't try many usernames. Counts are kept in memory for
 * {@value #WINDOW_MINUTES} minutes after the last failure.
 */
@Component
public class LoginThrottle {

	static final int WINDOW_MINUTES = 15;

	/** Failed sign-ins for one username from one address before it must wait */
	static final int MAX_PER_ACCOUNT = 5;

	/** Failed sign-ins from one address, any usernames, before it must wait */
	static final int MAX_PER_ADDRESS = 20;

	private final Cache<String, AtomicInteger> failures = Caffeine.newBuilder()
		.maximumSize(100_000)
		.expireAfterWrite(Duration.ofMinutes(WINDOW_MINUTES))
		.build();

	/**
	 * Counts a sign-in attempt as a failure before its password is checked, so attempts sent all at
	 * once can't get past the limit; {@link #succeeded} takes it back.
	 *
	 * @return false if attempts for this username from this address are refused for now (nothing counted)
	 */
	public synchronized boolean tryAttempt(String username, String address) {
		String account = accountKey(username, address);
		String from = addressKey(address);
		if (count(account) >= MAX_PER_ACCOUNT || count(from) >= MAX_PER_ADDRESS) {
			return false;
		}
		increment(account);
		increment(from);
		return true;
	}

	/** A correct password: clears the account's count from this address, and takes the attempt back from the address's */
	public synchronized void succeeded(String username, String address) {
		failures.invalidate(accountKey(username, address));
		AtomicInteger count = failures.getIfPresent(addressKey(address));
		if (count != null && count.decrementAndGet() <= 0) {
			failures.invalidate(addressKey(address));
		}
	}

	private int count(String key) {
		AtomicInteger count = failures.getIfPresent(key);
		return count == null ? 0 : count.get();
	}

	private void increment(String key) {
		// Re-put so the window restarts from the latest attempt
		AtomicInteger count = failures.get(key, ignored -> new AtomicInteger());
		count.incrementAndGet();
		failures.put(key, count);
	}

	private static String accountKey(String username, String address) {
		return "account:" + StaffAccounts.typed(username) + "@" + address;
	}

	private static String addressKey(String address) {
		return "address:" + address;
	}

}
