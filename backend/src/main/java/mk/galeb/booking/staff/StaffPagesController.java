package mk.galeb.booking.staff;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

/** Sign-in, the staff home with what each role can do, and the "no access" page. */
@Controller
class StaffPagesController {

	@GetMapping(StaffLoginFlow.LOGIN_PAGE)
	String login(Authentication authentication) {
		// Already signed in (e.g. a bookmarked sign-in page): straight to work
		if (authentication != null && authentication.isAuthenticated()
				&& !(authentication instanceof AnonymousAuthenticationToken)) {
			return "redirect:/staff";
		}
		return "staff/login";
	}

	@GetMapping({ "/staff", "/staff/" })
	String home() {
		return "staff/home";
	}

	/** Spring Security forwards refused requests here, whatever their method */
	@RequestMapping(path = "/staff/denied", method = { RequestMethod.GET, RequestMethod.POST })
	String denied(HttpServletResponse response) {
		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
		return "staff/denied";
	}

}
