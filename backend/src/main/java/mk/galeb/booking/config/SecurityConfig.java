package mk.galeb.booking.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import mk.galeb.booking.staff.StaffAccounts;
import mk.galeb.booking.staff.StaffLoginFlow;
import mk.galeb.booking.staff.StaffSessionCheck;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.access.RequestMatcherDelegatingAccessDeniedHandler;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Who may call what.
 * <ul>
 * <li>Public API: open, without sessions or cookies; browsers may call it only from the website.</li>
 * <li>Payment results: open to the bank (they arrive as form posts through the customer's browser)
 * and trusted only after their signature is checked.</li>
 * <li>Staff pages ({@code /staff/**}): signed in with a password, a session cookie and CSRF tokens;
 * drivers check tickets and see passenger lists, admins also manage orders and seats.</li>
 * <li>Everything else is refused.</li>
 * </ul>
 * Not set up when the application runs without its web server (the command-line account tools).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication
class SecurityConfig {

	/** Staff pages only an admin may open; the rest of /staff/** is for drivers too */
	static final String[] ADMIN_PATHS = { "/staff/orders", "/staff/orders/**", "/staff/tickets/**",
			"/staff/departures", "/staff/departures/**", "/staff/quota" };

	/**
	 * The staff pages load nothing from elsewhere. The camera is allowed for the scanner (blob: is
	 * its video stream and the QR library's worker).
	 */
	static final String STAFF_CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self'; style-src 'self'; "
			+ "img-src 'self' data: blob:; media-src 'self' blob:; worker-src 'self' blob:; connect-src 'self'; "
			+ "object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'";

	/**
	 * Paths of the public API and the payment results. The fake gateway's page ({@code /dev/**})
	 * gets its own chain, only when that gateway is active, so it can never be open in production.
	 */
	static final String[] PUBLIC_PATHS = { "/booking/**", "/orders/**", "/tickets/**", "/payments/**",
			"/actuator/health", "/actuator/health/**", "/error" };

	/** The fake gateway's "bank page": exists only while the fake gateway is active (never in prod) */
	@Bean
	@Order(0)
	@ConditionalOnProperty(name = "booking.gateway.type", havingValue = "fake")
	SecurityFilterChain fakeGatewayPage(HttpSecurity http) throws Exception {
		return http.securityMatcher("/dev/**")
			.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.requestCache(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.build();
	}

	@Bean
	@Order(1)
	SecurityFilterChain publicApi(HttpSecurity http) throws Exception {
		return http.securityMatcher(PUBLIC_PATHS)
			.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
			.cors(Customizer.withDefaults())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.requestCache(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.build();
	}

	/**
	 * Staff pages. The scanner's JSON calls get a bare 401 or 403 instead of the sign-in page, so
	 * the page can send the driver to sign in again instead of showing a wrong result.
	 */
	@Bean
	@Order(2)
	SecurityFilterChain staff(HttpSecurity http, StaffLoginFlow login, StaffAccounts accounts) throws Exception {
		RequestMatcher json = SecurityConfig::wantsJson;
		AccessDeniedHandlerImpl deniedPage = new AccessDeniedHandlerImpl();
		deniedPage.setErrorPage("/staff/denied");
		LinkedHashMap<RequestMatcher, AccessDeniedHandler> deniedJson = new LinkedHashMap<>();
		deniedJson.put(json, new AccessDeniedHandlerImpl());
		return http.securityMatcher("/staff", "/staff/**")
			.authorizeHttpRequests(requests -> requests
				.requestMatchers(StaffLoginFlow.LOGIN_PAGE, "/staff/denied", "/staff/assets/**").permitAll()
				.requestMatchers(ADMIN_PATHS).hasRole("ADMIN")
				.anyRequest().hasAnyRole("DRIVER", "ADMIN"))
			.formLogin(form -> form.loginPage(StaffLoginFlow.LOGIN_PAGE)
				.loginProcessingUrl(StaffLoginFlow.LOGIN_PAGE)
				.successHandler(login)
				.failureHandler(login))
			.addFilterBefore(login.throttleFilter(), UsernamePasswordAuthenticationFilter.class)
			// A session whose account was turned off or changed since sign-in ends here
			.addFilterBefore(new StaffSessionCheck(accounts), AuthorizationFilter.class)
			.logout(logout -> logout.logoutUrl("/staff/logout").logoutSuccessUrl(StaffLoginFlow.LOGIN_PAGE + "?logout"))
			.exceptionHandling(exceptions -> exceptions
				.defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), json)
				// Everything else (pages, whatever the browser accepts) goes to the sign-in page
				.defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint(StaffLoginFlow.LOGIN_PAGE),
						AnyRequestMatcher.INSTANCE)
				// Includes a missing or expired CSRF token, e.g. a page left open past the session
				.accessDeniedHandler(new RequestMatcherDelegatingAccessDeniedHandler(deniedJson, deniedPage)))
			.headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(STAFF_CONTENT_SECURITY_POLICY))
				.addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", "camera=(self), microphone=(), geolocation=()"))
				.addHeaderWriter(new StaticHeadersWriter("Referrer-Policy", "same-origin")))
			.httpBasic(AbstractHttpConfigurer::disable)
			.build();
	}

	@Bean
	@Order(3)
	SecurityFilterChain everythingElse(HttpSecurity http) throws Exception {
		return http.authorizeHttpRequests(requests -> requests.anyRequest().denyAll())
			.csrf(Customizer.withDefaults())
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.build();
	}

	/** The scanner's calls ask for JSON */
	private static boolean wantsJson(HttpServletRequest request) {
		String accept = request.getHeader("Accept");
		return accept != null && accept.contains("application/json");
	}

	/** Browsers may call the public API only from the website's origins */
	@Bean
	CorsConfigurationSource corsConfigurationSource(BookingProperties properties) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOrigins(properties.corsAllowedOrigins());
		cors.setAllowedMethods(List.of("GET", "POST"));
		cors.setAllowedHeaders(List.of("Content-Type"));
		cors.setAllowCredentials(false);
		cors.setMaxAge(Duration.ofHours(1));

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/booking/**", cors);
		source.registerCorsConfiguration("/orders/**", cors);
		source.registerCorsConfiguration("/tickets/**", cors);
		return source;
	}

}
