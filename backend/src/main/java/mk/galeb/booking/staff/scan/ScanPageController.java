package mk.galeb.booking.staff.scan;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.ticket.TicketTokenSigner;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** The scanner page: pick the departure, then scan with the camera or type ticket numbers. */
@Controller
class ScanPageController {

	/** The suggested departure is the first one that left at most this long ago */
	private static final int SUGGEST_MINUTES_BEFORE = 45;

	private final StaffRuns runs;

	private final TicketTokenSigner signer;

	private final Clock clock;

	ScanPageController(StaffRuns runs, TicketTokenSigner signer, Clock clock) {
		this.runs = runs;
		this.signer = signer;
		this.clock = clock;
	}

	@GetMapping("/staff/scan")
	String page(Model model) {
		LocalDate today = SkopjeTime.today(clock);
		List<StaffRuns.RunChoice> todays = runs.on(today);
		LocalTime since = SkopjeTime.now(clock).toLocalTime().minusMinutes(SUGGEST_MINUTES_BEFORE);
		String suggested = todays.stream()
			.filter(run -> !run.departure().isBefore(since))
			.findFirst()
			.or(() -> todays.stream().reduce((first, second) -> second))
			.map(run -> run.date() + "|" + run.id())
			.orElse(null);
		model.addAttribute("today", today);
		model.addAttribute("todayRuns", todays);
		model.addAttribute("yesterday", today.minusDays(1));
		model.addAttribute("yesterdayRuns", runs.overnightFrom(today.minusDays(1)));
		model.addAttribute("suggested", suggested);
		model.addAttribute("ticketKeys", String.join(" ", signer.publicKeysSpki()));
		return "staff/scan";
	}

}
