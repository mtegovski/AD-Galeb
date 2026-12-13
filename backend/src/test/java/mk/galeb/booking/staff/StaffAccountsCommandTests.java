package mk.galeb.booking.staff;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import mk.galeb.booking.CapturedMail;
import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.TestDatabase;
import mk.galeb.booking.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The account commands as run on the server: the application without its web server (as
 * {@link StaffAccountsCommand} starts it), the password from standard input.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = "booking.jobs.enabled=false")
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class StaffAccountsCommandTests {

	@Autowired
	ApplicationContext context;

	@Autowired
	StaffAccounts accounts;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	JdbcClient jdbc;

	@Test
	void startsWithoutTheWebServer() {
		assertThat(context).isNotInstanceOf(WebApplicationContext.class);
	}

	@Test
	void createsAnAdminWithThePasswordFromStandardInput() {
		TestDatabase.clean(jdbc);
		InputStream stdin = System.in;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try {
			System.setIn(new ByteArrayInputStream("a long enough password\n".getBytes(StandardCharsets.UTF_8)));
			int exit = StaffAccountsCommand.run(
					new StaffAccountsCommand.Request(StaffAccountsCommand.Action.CREATE_ADMIN, "Office"), accounts,
					new PrintStream(output, true, StandardCharsets.UTF_8));
			assertThat(exit).isZero();
		}
		finally {
			System.setIn(stdin);
		}

		StaffUser office = (StaffUser) accounts.loadUserByUsername("office");
		assertThat(office.role()).isEqualTo(StaffRole.ADMIN);
		assertThat(passwordEncoder.matches("a long enough password", office.getPassword())).isTrue();
		assertThat(output.toString(StandardCharsets.UTF_8)).contains("Created admin account 'office'");
	}

}
