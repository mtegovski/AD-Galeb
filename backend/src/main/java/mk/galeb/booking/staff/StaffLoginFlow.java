package mk.galeb.booking.staff;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The staff sign-in around Spring Security's form login: refuses attempts while
 * {@link LoginThrottle} says so, and counts failures and successes. Every refusal looks the same
 * whether or not the username exists.
 */
@Component
public class StaffLoginFlow implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

	public static final String LOGIN_PAGE = "/staff/login";

	/**
	 * A sign-in attempt, matched the way form login matches its processing URL (a path pattern on the
	 * request's path), so no spelling of the URL reaches the password check without the throttle
	 */
	static final RequestMatcher SIGN_IN = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, LOGIN_PAGE);

	private static final Logger log = LoggerFactory.getLogger(StaffLoginFlow.class);

	private final LoginThrottle throttle;

	private final SavedRequestAwareAuthenticationSuccessHandler afterSuccess = new SavedRequestAwareAuthenticationSuccessHandler();

	StaffLoginFlow(LoginThrottle throttle) {
		this.throttle = throttle;
		afterSuccess.setDefaultTargetUrl("/staff");
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
			Authentication authentication) throws IOException, ServletException {
		throttle.succeeded(authentication.getName(), request.getRemoteAddr());
		log.info("Staff {} signed in from {}", authentication.getName(), request.getRemoteAddr());
		afterSuccess.onAuthenticationSuccess(request, response, authentication);
	}

	@Override
	public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException {
		String username = request.getParameter("username");
		throttle.failed(username, request.getRemoteAddr());
		log.info("Failed staff sign-in for '{}' from {}", StaffAccounts.normalize(username), request.getRemoteAddr());
		response.sendRedirect(request.getContextPath() + LOGIN_PAGE + "?error");
	}

	/** Goes before the form login filter: a blocked attempt never reaches the password check */
	public OncePerRequestFilter throttleFilter() {
		return new OncePerRequestFilter() {

			@Override
			protected boolean shouldNotFilter(HttpServletRequest request) {
				return !SIGN_IN.matches(request);
			}

			@Override
			protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
					FilterChain chain) throws ServletException, IOException {
				String username = request.getParameter("username");
				if (throttle.blocked(username, request.getRemoteAddr())) {
					log.warn("Staff sign-in for '{}' from {} refused: too many failures",
							StaffAccounts.normalize(username), request.getRemoteAddr());
					response.sendRedirect(request.getContextPath() + LOGIN_PAGE + "?locked");
					return;
				}
				chain.doFilter(request, response);
			}

		};
	}

}
