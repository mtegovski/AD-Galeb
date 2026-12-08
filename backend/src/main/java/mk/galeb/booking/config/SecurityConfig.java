package mk.galeb.booking.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Who may call what.
 * <ul>
 * <li>Public API: open, without sessions or cookies; browsers may call it only from the website.</li>
 * <li>Payment results: open to the bank (they arrive as form posts through the customer's browser)
 * and trusted only after their signature is checked.</li>
 * <li>Everything else, including the staff pages until their login is added, is refused.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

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

	@Bean
	@Order(2)
	SecurityFilterChain everythingElse(HttpSecurity http) throws Exception {
		return http.authorizeHttpRequests(requests -> requests.anyRequest().denyAll())
			.csrf(Customizer.withDefaults())
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.build();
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
