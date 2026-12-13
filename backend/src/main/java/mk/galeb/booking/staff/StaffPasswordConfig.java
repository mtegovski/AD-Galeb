package mk.galeb.booking.staff;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Password hashes are stored with their scheme ("{bcrypt}…"), so a stronger one can be adopted
 * later while existing passwords keep working. Also used by the command-line account tools,
 * which run without the web server.
 */
@Configuration(proxyBeanMethods = false)
class StaffPasswordConfig {

	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

}
