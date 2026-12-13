package mk.galeb.booking.staff;

import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Staff accounts: created and changed from the server's command line ({@link StaffAccountsCommand}),
 * and looked up when someone signs in.
 */
@Service
public class StaffAccounts implements UserDetailsService {

	/** Letters, digits, dot, dash and underscore; what a driver can type on a phone */
	private static final Pattern USERNAME = Pattern.compile("[a-z0-9._-]{3,64}");

	static final int MIN_PASSWORD_LENGTH = 12;

	private final StaffUserRepository repository;

	private final PasswordEncoder passwordEncoder;

	StaffAccounts(StaffUserRepository repository, PasswordEncoder passwordEncoder) {
		this.repository = repository;
		this.passwordEncoder = passwordEncoder;
	}

	/** The form of a username that is stored and compared: trimmed, lower case */
	public static String normalize(String username) {
		return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
	}

	/**
	 * A typed username, safe to log and to use as a key: the normalized name if it could be an
	 * account, otherwise one placeholder (no line breaks in the log, no megabyte-long keys)
	 */
	public static String typed(String username) {
		String name = normalize(username);
		return USERNAME.matcher(name).matches() ? name : "(not a username)";
	}

	@Override
	public UserDetails loadUserByUsername(String username) {
		return repository.findByUsername(normalize(username))
			.orElseThrow(() -> new UsernameNotFoundException("No such staff account"));
	}

	/**
	 * Creates the account, or resets the password and role of an existing one (and turns it on).
	 *
	 * @return whether the account is new
	 * @throws IllegalArgumentException for a username or password that isn't allowed
	 */
	public boolean save(String username, String password, StaffRole role) {
		String name = normalize(username);
		if (!USERNAME.matcher(name).matches()) {
			throw new IllegalArgumentException(
					"A username has 3 to 64 characters: letters a-z, digits, '.', '-' and '_'");
		}
		if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
			throw new IllegalArgumentException("A password has at least " + MIN_PASSWORD_LENGTH + " characters");
		}
		return repository.save(name, passwordEncoder.encode(password), role);
	}

	/**
	 * Whether a signed-in session may go on: the account is still on, and its password and role
	 * haven't been set again since the session began
	 */
	public boolean stillValid(StaffUser user) {
		return repository.current(user.id(), user.credentialsVersion());
	}

	/**
	 * Turns the account off; it can't sign in until saved again, and its open sessions end at
	 * their next request.
	 *
	 * @return whether the account exists
	 */
	public boolean deactivate(String username) {
		return repository.deactivate(normalize(username));
	}

}
