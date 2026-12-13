package mk.galeb.booking.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import mk.galeb.booking.CapturedMail;
import mk.galeb.booking.PaidEventsRecorder;
import mk.galeb.booking.StaffTestSupport;
import mk.galeb.booking.TestDatabase;
import mk.galeb.booking.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Who may open which staff page (docs/online-booking.md §10, §14). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestcontainersConfiguration.class, PaidEventsRecorder.class, CapturedMail.class })
@Testcontainers(disabledWithoutDocker = true)
class StaffSecurityTests {

	/** Every test signs in from its own address, so the sign-in throttle's counts don't add up across tests */
	static final AtomicInteger addresses = new AtomicInteger();

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	StaffAccounts accounts;

	StaffUser driver;

	StaffUser admin;

	RequestPostProcessor from;

	@BeforeEach
	void setUp() {
		TestDatabase.clean(jdbc);
		accounts.save("driver", StaffTestSupport.PASSWORD, StaffRole.DRIVER);
		accounts.save("admin", StaffTestSupport.PASSWORD, StaffRole.ADMIN);
		driver = (StaffUser) accounts.loadUserByUsername("driver");
		admin = (StaffUser) accounts.loadUserByUsername("admin");
		String address = "10.0.0." + addresses.incrementAndGet();
		from = request -> {
			request.setRemoteAddr(address);
			return request;
		};
	}

	MockHttpServletRequestBuilder signIn(String username, String password) {
		return post("/staff/login").param("username", username).param("password", password).with(csrf()).with(from);
	}

	@Test
	void pagesSendStrangersToSignIn() throws Exception {
		mvc.perform(get("/staff/scan")).andExpect(status().isFound()).andExpect(redirectedUrl("/staff/login"));
		mvc.perform(get("/staff")).andExpect(status().isFound());
	}

	@Test
	void scannerCallsGetABare401() throws Exception {
		mvc.perform(post("/staff/scan").with(csrf())
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"GL22222222\",\"run\":\"R1-0530\",\"date\":\"2026-12-12\"}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void signInWithTheRightPassword() throws Exception {
		mvc.perform(signIn("Driver ", StaffTestSupport.PASSWORD)).andExpect(redirectedUrl("/staff"));
	}

	@Test
	void wrongPasswordOrUnknownNameLookTheSame() throws Exception {
		mvc.perform(signIn("driver", "wrong password!")).andExpect(redirectedUrl("/staff/login?error"));
		mvc.perform(signIn("nobody", "wrong password!")).andExpect(redirectedUrl("/staff/login?error"));
	}

	@Test
	void lockedOutAfterFiveFailures() throws Exception {
		for (int i = 0; i < LoginThrottle.MAX_PER_ACCOUNT; i++) {
			mvc.perform(signIn("driver", "wrong password!")).andExpect(redirectedUrl("/staff/login?error"));
		}
		mvc.perform(signIn("driver", StaffTestSupport.PASSWORD)).andExpect(redirectedUrl("/staff/login?locked"));

		// Only from that address: the driver can still sign in on their own phone
		mvc.perform(post("/staff/login").param("username", "driver")
			.param("password", StaffTestSupport.PASSWORD)
			.with(csrf())
			.with(request -> {
				request.setRemoteAddr("10.1.0.1");
				return request;
			})).andExpect(redirectedUrl("/staff"));
	}

	@Test
	void noSpellingOfTheAddressGetsPastTheLockOut() throws Exception {
		for (int i = 0; i < LoginThrottle.MAX_PER_ACCOUNT; i++) {
			mvc.perform(signIn("driver", "wrong password!"));
		}
		for (String url : List.of("/staff/login", "/staff/login/", "/staff//login", "/staff/./login",
				"/staff/login;x=1", "/staff/%6Cogin", "/STAFF/login")) {
			try {
				mvc.perform(post(url).param("username", "driver")
					.param("password", StaffTestSupport.PASSWORD)
					.with(csrf())
					.with(from)).andExpect(unauthenticated());
			}
			catch (RequestRejectedException rejectedByTheFirewall) {
				// as good as refused
			}
		}
	}

	@Test
	void disabledAccountsCantSignIn() throws Exception {
		accounts.deactivate("driver");
		mvc.perform(signIn("driver", StaffTestSupport.PASSWORD)).andExpect(redirectedUrl("/staff/login?error"));
	}

	/** Signs in through the form, as a phone would, and returns the session it got */
	MockHttpSession signedIn(String username) throws Exception {
		return (MockHttpSession) mvc.perform(signIn(username, StaffTestSupport.PASSWORD))
			.andExpect(redirectedUrl("/staff"))
			.andReturn()
			.getRequest()
			.getSession(false);
	}

	@Test
	void disablingAnAccountEndsItsOpenSessions() throws Exception {
		MockHttpSession session = signedIn("driver");
		mvc.perform(get("/staff/scan").session(session)).andExpect(status().isOk());

		accounts.deactivate("driver");

		mvc.perform(get("/staff/scan").session(session)).andExpect(redirectedUrl("/staff/login"));
		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	void aNewPasswordOrRoleEndsOpenSessions() throws Exception {
		MockHttpSession session = signedIn("admin");
		mvc.perform(get("/staff/orders").session(session)).andExpect(status().isOk());

		accounts.save("admin", StaffTestSupport.PASSWORD, StaffRole.DRIVER);

		// The scanner's calls get a bare 401, so the page sends the driver to sign in again
		mvc.perform(post("/staff/scan").session(session).with(csrf())
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"GL22222222\",\"run\":\"R1-0530\",\"date\":\"2026-12-12\"}"))
			.andExpect(status().isUnauthorized());
		// Signing in again gets the new role
		MockHttpSession again = signedIn("admin");
		mvc.perform(get("/staff/orders").session(again)).andExpect(status().isForbidden());
	}

	@Test
	void signingInOftenFromOneAddressDoesntLockIt() throws Exception {
		// A depot's shared Wi-Fi: every driver signs in from the same address
		for (int i = 0; i < LoginThrottle.MAX_PER_ADDRESS + 5; i++) {
			mvc.perform(signIn("driver", StaffTestSupport.PASSWORD)).andExpect(redirectedUrl("/staff"));
		}
	}

	@Test
	void oddUsernamesAreNeitherLoggedNorKeptAsTyped() throws Exception {
		assertThat(StaffAccounts.typed(" Driver ")).isEqualTo("driver");
		assertThat(StaffAccounts.typed("driver\nINFO forged line")).isEqualTo("(not a username)");
		assertThat(StaffAccounts.typed("x".repeat(100_000))).isEqualTo("(not a username)");
		assertThat(StaffAccounts.typed(null)).isEqualTo("(not a username)");
		mvc.perform(signIn("driver\r\nforged", "wrong password!")).andExpect(redirectedUrl("/staff/login?error"));
	}

	@Test
	void signInNeedsTheFormsToken() throws Exception {
		mvc.perform(post("/staff/login").param("username", "driver").param("password", StaffTestSupport.PASSWORD))
			.andExpect(status().isForbidden());
	}

	@Test
	void driversScanButDontManageOrders() throws Exception {
		mvc.perform(get("/staff/scan").with(user(driver))).andExpect(status().isOk());
		mvc.perform(get("/staff/manifest").with(user(driver))).andExpect(status().isOk());
		mvc.perform(get("/staff/orders").with(user(driver)))
			.andExpect(status().isForbidden())
			.andExpect(forwardedUrl("/staff/denied"));
		mvc.perform(get("/staff/departures").with(user(driver))).andExpect(status().isForbidden());
		mvc.perform(post("/staff/tickets/1/void").with(user(driver)).with(csrf())).andExpect(status().isForbidden());
	}

	@Test
	void homeShowsWhatTheRoleCanDo() throws Exception {
		String driverHome = mvc.perform(get("/staff").with(user(driver)))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(driverHome).contains("Скенирај билети", "Список на патници").doesNotContain("Нарачки");

		String adminHome = mvc.perform(get("/staff").with(user(admin)))
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(adminHome).contains("Нарачки", "Поаѓања и места");
	}

	@Test
	void theNoAccessPage() throws Exception {
		String page = mvc.perform(get("/staff/denied"))
			.andExpect(status().isForbidden())
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(page).contains("Нема пристап", "Најави се повторно");
	}

	@Test
	void adminsManageOrders() throws Exception {
		mvc.perform(get("/staff/orders").with(user(admin))).andExpect(status().isOk());
		mvc.perform(get("/staff/departures").with(user(admin))).andExpect(status().isOk());
	}

	@Test
	void scanningNeedsTheCsrfToken() throws Exception {
		mvc.perform(post("/staff/scan").with(user(driver))
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"GL22222222\",\"run\":\"R1-0530\",\"date\":\"2026-12-12\"}"))
			.andExpect(status().isForbidden());
	}

	@Test
	void scanErrorsAreJson() throws Exception {
		mvc.perform(post("/staff/scan").with(user(driver))
			.with(csrf())
			.accept(MediaType.APPLICATION_JSON)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"GL22222222\",\"run\":\"R99-0000\",\"date\":\"2026-12-12\"}"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.error").value("UNKNOWN_RUN"));
	}

	@Test
	void scannerPageHasTheTokenAndTheRuns() throws Exception {
		String page = mvc.perform(get("/staff/scan").with(user(driver)))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(page).contains("data-csrf-token=", "R1-0530", "Охрид – Скопје", "/staff/assets/scan.js");
	}

	@Test
	void staffPagesAllowTheCameraAndNothingFromElsewhere() throws Exception {
		mvc.perform(get("/staff/login"))
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("default-src 'self'")))
			.andExpect(header().string("Permissions-Policy", org.hamcrest.Matchers.containsString("camera=(self)")))
			.andExpect(header().string("X-Frame-Options", "DENY"));
	}

	/** deploy/Caddyfile adds no headers: behind it (X-Forwarded-Proto https) the app sends HSTS itself */
	@Test
	void httpsThroughTheProxyGetsHsts() throws Exception {
		for (String path : List.of("/staff/login", "/actuator/health")) {
			mvc.perform(get(path).header("X-Forwarded-Proto", "https"))
				.andExpect(header().string("Strict-Transport-Security", org.hamcrest.Matchers.startsWith("max-age=31536000")));
		}
		mvc.perform(get("/staff/login")).andExpect(header().doesNotExist("Strict-Transport-Security"));
	}

	@Test
	void theScannerLibraryIsServed() throws Exception {
		mvc.perform(get("/staff/assets/vendor/qr-scanner/1.4.2/qr-scanner.min.js")).andExpect(status().isOk());
		mvc.perform(get("/staff/assets/scan.js")).andExpect(status().isOk());
	}

	@Test
	void runsForThePicker() throws Exception {
		mvc.perform(get("/staff/runs").param("date", "2026-12-12").with(user(driver)).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].id").value("R1-0530"))
			.andExpect(jsonPath("$[?(@.id == 'R2-0800')].fromOhrid").value(false));
	}

	@Test
	void signOut() throws Exception {
		mvc.perform(post("/staff/logout").with(user(driver)).with(csrf()))
			.andExpect(redirectedUrl("/staff/login?logout"));
	}

	@Test
	void accountCommands() {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);

		assertThat(StaffAccountsCommand.parse(new String[] { "--server.port=9000", "--create-driver=Marko" }))
			.contains(new StaffAccountsCommand.Request(StaffAccountsCommand.Action.CREATE_DRIVER, "Marko"));
		assertThat(StaffAccountsCommand.parse(new String[] { "--server.port=9000" })).isEmpty();

		assertThat(StaffAccountsCommand.run(
				new StaffAccountsCommand.Request(StaffAccountsCommand.Action.DISABLE, "driver"), accounts, out))
			.isZero();
		assertThat(accounts.loadUserByUsername("driver").isEnabled()).isFalse();
		assertThat(StaffAccountsCommand.run(
				new StaffAccountsCommand.Request(StaffAccountsCommand.Action.DISABLE, "nobody"), accounts, out))
			.isEqualTo(1);
	}

	@Test
	void accountRules() {
		assertThat(accounts.save("New.Driver", StaffTestSupport.PASSWORD, StaffRole.DRIVER)).isTrue();
		assertThat(accounts.save("new.driver", StaffTestSupport.PASSWORD + "!", StaffRole.ADMIN)).isFalse();
		assertThat(((StaffUser) accounts.loadUserByUsername("NEW.DRIVER")).role()).isEqualTo(StaffRole.ADMIN);
		assertThat(accounts.loadUserByUsername("new.driver").getPassword()).startsWith("{bcrypt}");

		assertThatThrownBy(() -> accounts.save("Нов", StaffTestSupport.PASSWORD, StaffRole.DRIVER))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> accounts.save("short", "too short", StaffRole.DRIVER))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
