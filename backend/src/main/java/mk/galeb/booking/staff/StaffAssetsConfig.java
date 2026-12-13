package mk.galeb.booking.staff;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Libraries for the staff pages (WebJars) under {@code /staff/assets/vendor/}, so they share the
 * staff pages' security rules and content policy and nothing loads from a CDN.
 */
@Configuration(proxyBeanMethods = false)
class StaffAssetsConfig implements WebMvcConfigurer {

	@Override
	public void addResourceHandlers(ResourceHandlerRegistry registry) {
		registry.addResourceHandler("/staff/assets/vendor/**")
			.addResourceLocations("classpath:/META-INF/resources/webjars/");
	}

}
