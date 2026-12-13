package mk.galeb.booking.staff.admin;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.staff.StaffMessages;
import mk.galeb.booking.staff.StaffUser;
import mk.galeb.booking.staff.scan.StaffRuns;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Online seats per departure from Ohrid on a date, and closing a departure's online sales. */
@Controller
class DeparturesController {

	private static final Logger log = LoggerFactory.getLogger(DeparturesController.class);

	private final StaffRuns runs;

	private final QuotaService quota;

	private final Clock clock;

	DeparturesController(StaffRuns runs, QuotaService quota, Clock clock) {
		this.runs = runs;
		this.quota = quota;
		this.clock = clock;
	}

	/** One departure's line on the page */
	public record Departure(StaffRuns.RunChoice run, QuotaService.DepartureSeats seats) {
	}

	@GetMapping("/staff/departures")
	String page(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			Model model) {
		LocalDate day = date == null ? SkopjeTime.today(clock) : date;
		List<Departure> departures = runs.on(day)
			.stream()
			.filter(StaffRuns.RunChoice::fromOhrid)
			.map(run -> new Departure(run, quota.seats(run.id(), day)))
			.toList();
		model.addAttribute("date", day);
		model.addAttribute("departures", departures);
		model.addAttribute("maxCapacity", QuotaService.MAX_CAPACITY);
		return "staff/departures";
	}

	@PostMapping("/staff/quota")
	String change(@RequestParam String run, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@RequestParam int capacity, @RequestParam(defaultValue = "false") boolean salesClosed,
			@AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		boolean known = runs.on(date).stream().anyMatch(choice -> choice.id().equals(run) && choice.fromOhrid());
		try {
			if (!known) {
				throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "UNKNOWN_RUN",
						"No such departure from Ohrid");
			}
			quota.change(run, date, capacity, salesClosed);
			log.info("Quota of {} {} set to {} seats{} by {}", run, date, capacity, salesClosed ? ", sales closed" : "",
					staff.getUsername());
			redirect.addFlashAttribute("notice", run + ": " + capacity + " места"
					+ (salesClosed ? ", онлајн продажбата е затворена." : ", продажбата е отворена."));
		}
		catch (BookingException e) {
			redirect.addFlashAttribute("error", StaffMessages.of(e.code(), e.getMessage()));
		}
		redirect.addAttribute("date", date.toString());
		return "redirect:/staff/departures";
	}

}
