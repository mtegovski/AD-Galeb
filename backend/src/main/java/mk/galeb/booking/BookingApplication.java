package mk.galeb.booking;

import java.util.Optional;

import mk.galeb.booking.staff.StaffAccountsCommand;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Online booking API for AD Galeb: tickets for intercity departures from Ohrid.
 * <p>
 * Boot's default in-memory user (with a generated password) is off: staff sign in with accounts
 * from the database, made with the command-line options in {@link StaffAccountsCommand}.
 */
@SpringBootApplication(excludeName = "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration")
@ConfigurationPropertiesScan
public class BookingApplication {

	public static void main(String[] args) {
		Optional<Integer> accountCommand = StaffAccountsCommand.runIfRequested(BookingApplication.class, args);
		if (accountCommand.isPresent()) {
			System.exit(accountCommand.get());
		}
		SpringApplication.run(BookingApplication.class, args);
	}

}
