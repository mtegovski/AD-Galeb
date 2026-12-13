package mk.galeb.booking.staff;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ends a staff session whose account was turned off, or given a new password or role, since it
 * signed in. The account tools run as a separate process on the server, so they can't reach the
 * running app's sessions: each staff request checks the account in the database instead (a
 * one-row lookup; staff traffic is small). The request then goes on as a stranger: pages go to
 * the sign-in page, the scanner's calls get a 401.
 *
 * <p>Goes in the staff filter chain before authorization; not a bean, so it doesn't also run as a
 * servlet filter on every other request.
 */
public class StaffSessionCheck extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(StaffSessionCheck.class);

	private final StaffAccounts accounts;

	public StaffSessionCheck(StaffAccounts accounts) {
		this.accounts = accounts;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof StaffUser user
				&& !accounts.stillValid(user)) {
			log.info("Session of staff {} ended: the account was changed or turned off", user.getUsername());
			SecurityContextHolder.clearContext();
			HttpSession session = request.getSession(false);
			if (session != null) {
				session.invalidate();
			}
		}
		chain.doFilter(request, response);
	}

}
