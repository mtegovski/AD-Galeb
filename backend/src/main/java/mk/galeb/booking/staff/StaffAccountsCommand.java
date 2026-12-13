package mk.galeb.booking.staff;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Staff accounts from the server's command line, with the same environment as the service:
 *
 * <pre>
 * java -jar booking.jar --create-admin=ana      # new admin, or new password for an existing one
 * java -jar booking.jar --create-driver=marko   # the same for a driver
 * java -jar booking.jar --disable-staff=marko   # can no longer sign in
 * </pre>
 *
 * The password is asked for (twice) and never given as an argument, where the shell history and
 * the process list would keep it. Without a terminal it is read from the first line of standard
 * input. The application starts without its web server and scheduled jobs, does the one thing and
 * stops.
 */
public final class StaffAccountsCommand {

	private static final String CREATE_ADMIN = "--create-admin=";

	private static final String CREATE_DRIVER = "--create-driver=";

	private static final String DISABLE = "--disable-staff=";

	private StaffAccountsCommand() {
	}

	/** What was asked for on the command line */
	record Request(Action action, String username) {
	}

	enum Action {
		CREATE_ADMIN, CREATE_DRIVER, DISABLE
	}

	/** The account command among the arguments, if there is one */
	static Optional<Request> parse(String[] args) {
		for (String arg : args) {
			if (arg.startsWith(CREATE_ADMIN)) {
				return Optional.of(new Request(Action.CREATE_ADMIN, arg.substring(CREATE_ADMIN.length())));
			}
			if (arg.startsWith(CREATE_DRIVER)) {
				return Optional.of(new Request(Action.CREATE_DRIVER, arg.substring(CREATE_DRIVER.length())));
			}
			if (arg.startsWith(DISABLE)) {
				return Optional.of(new Request(Action.DISABLE, arg.substring(DISABLE.length())));
			}
		}
		return Optional.empty();
	}

	/**
	 * Runs the account command if the arguments have one.
	 *
	 * @return the exit code, or empty when there's no account command (start the service instead)
	 */
	public static Optional<Integer> runIfRequested(Class<?> application, String[] args) {
		Optional<Request> request = parse(args);
		if (request.isEmpty()) {
			return Optional.empty();
		}
		String[] others = Arrays.stream(args).filter(arg -> parse(new String[] { arg }).isEmpty()).toArray(String[]::new);
		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(application)
			.web(WebApplicationType.NONE)
			.properties("booking.jobs.enabled=false", "spring.main.banner-mode=off")
			.run(others)) {
			return Optional.of(run(request.get(), context.getBean(StaffAccounts.class), System.out));
		}
	}

	static int run(Request request, StaffAccounts accounts, PrintStream out) {
		String username = StaffAccounts.normalize(request.username());
		try {
			if (request.action() == Action.DISABLE) {
				if (!accounts.deactivate(username)) {
					out.println("No staff account '" + username + "'.");
					return 1;
				}
				out.println("Staff account '" + username + "' can no longer sign in.");
				return 0;
			}
			StaffRole role = request.action() == Action.CREATE_ADMIN ? StaffRole.ADMIN : StaffRole.DRIVER;
			String password = readPassword(out);
			boolean created = accounts.save(username, password, role);
			out.println((created ? "Created " : "Updated ") + role.name().toLowerCase() + " account '" + username + "'.");
			return 0;
		}
		catch (IllegalArgumentException | IOException e) {
			out.println(e.getMessage());
			return 1;
		}
	}

	private static String readPassword(PrintStream out) throws IOException {
		Console console = System.console();
		if (console != null && console.isTerminal()) {
			char[] first = console.readPassword("Password (at least %d characters): ", StaffAccounts.MIN_PASSWORD_LENGTH);
			char[] second = console.readPassword("Password again: ");
			if (first == null || second == null || !Arrays.equals(first, second)) {
				throw new IllegalArgumentException("The passwords don't match.");
			}
			return new String(first);
		}
		out.println("Reading the password from standard input.");
		String line = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
		if (line == null) {
			throw new IllegalArgumentException("No password given.");
		}
		return line;
	}

}
