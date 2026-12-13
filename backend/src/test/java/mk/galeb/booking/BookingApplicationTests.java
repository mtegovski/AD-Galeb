package mk.galeb.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import mk.galeb.booking.timetable.Timetable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

/** The whole application against a real MySQL: migrations, timetable, security. Needs Docker. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class BookingApplicationTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	Timetable timetable;

	@Test
	void migrationsCreateTheSchema() {
		Integer tables = jdbc.sql("""
				SELECT COUNT(*) FROM information_schema.tables
				WHERE table_schema = DATABASE()
				  AND table_name IN ('run_quota', 'orders', 'order_passengers', 'tickets', 'ticket_coupons',
				                     'payment_events', 'email_log', 'staff_users', 'shedlock')""")
			.query(Integer.class)
			.single();
		assertThat(tables).isEqualTo(9);
	}

	@Test
	void timetableIsLoaded() {
		assertThat(timetable.run("R1-0530")).isPresent();
	}

	@Test
	void healthIsPublic() throws Exception {
		mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void unknownApiAddressIsNotFound() throws Exception {
		mvc.perform(get("/booking/nothing"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.error").value("NOT_FOUND"));
	}

	@Test
	void otherActuatorEndpointsAreNotExposed() throws Exception {
		mvc.perform(get("/actuator/env")).andExpect(status().is4xxClientError());
	}

	@Test
	void staffPagesNeedASignIn() throws Exception {
		mvc.perform(get("/staff/scan")).andExpect(status().isFound());
	}

	@Test
	void otherAddressesAreRefused() throws Exception {
		mvc.perform(get("/webjars/qr-scanner/1.4.2/qr-scanner.min.js")).andExpect(status().isForbidden());
	}

	@Test
	void websiteMayCallThePublicApi() throws Exception {
		mvc.perform(options("/booking/options").header("Origin", "https://galeb.mk")
			.header("Access-Control-Request-Method", "GET"))
			.andExpect(status().isOk())
			.andExpect(header().string("Access-Control-Allow-Origin", "https://galeb.mk"));
	}

	@Test
	void websiteMayCancelABookingFromTheBrowser() throws Exception {
		// The cancel button posts JSON from the website: the browser asks first
		mvc.perform(options("/orders/{id}/cancel", "abc").header("Origin", "https://galeb.mk")
			.header("Access-Control-Request-Method", "POST")
			.header("Access-Control-Request-Headers", "content-type"))
			.andExpect(status().isOk())
			.andExpect(header().string("Access-Control-Allow-Origin", "https://galeb.mk"))
			.andExpect(header().string("Access-Control-Allow-Methods", org.hamcrest.Matchers.containsString("POST")));
	}

	@Test
	void otherSitesMayNotCallThePublicApi() throws Exception {
		mvc.perform(options("/booking/options").header("Origin", "https://evil.example")
			.header("Access-Control-Request-Method", "GET"))
			.andExpect(status().isForbidden());
	}

}
