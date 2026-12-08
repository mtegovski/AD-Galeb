package mk.galeb.booking;

import org.springframework.boot.SpringApplication;

/**
 * Runs the application locally against a MySQL started by Testcontainers (needs Docker, not a
 * local MySQL): {@code ./mvnw spring-boot:test-run}.
 */
public class TestBookingApplication {

	public static void main(String[] args) {
		SpringApplication.from(BookingApplication::main)
			.with(TestcontainersConfiguration.class)
			.withAdditionalProfiles("dev")
			.run(args);
	}

}
