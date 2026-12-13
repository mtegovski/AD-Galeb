package mk.galeb.booking.staff.admin;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.order.DepartureCancellations;
import mk.galeb.booking.quota.QuotaService;
import mk.galeb.booking.staff.StaffMessages;
import mk.galeb.booking.staff.StaffTime;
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

/**
 * Online seats per departure from Ohrid on a date, closing a departure's online sales, and
 * cancelling a departure (docs/online-booking.md §18): cancel, tell the passengers, or take the
 * cancellation back while nobody has been told.
 */
@Controller
class DeparturesController {

	private static final Logger log = LoggerFactory.getLogger(DeparturesController.class);

	private final StaffRuns runs;

	private final QuotaService quota;

	private final DepartureCancellations cancellations;

	private final Clock clock;

	DeparturesController(StaffRuns runs, QuotaService quota, DepartureCancellations cancellations, Clock clock) {
		this.runs = runs;
		this.quota = quota;
		this.cancellations = cancellations;
		this.clock = clock;
	}

	/** One departure's line on the page; {@code orders} only for a cancelled one */
	public record Departure(StaffRuns.RunChoice run, QuotaService.DepartureSeats seats,
			DepartureCancellations.Summary orders) {

		/** When it was cancelled, in North Macedonia time; null if it wasn't */
		public LocalDateTime cancelledLocal() {
			return seats.cancelledAt() == null ? null : StaffTime.local(seats.cancelledAt());
		}

	}

	@GetMapping("/staff/departures")
	String page(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			Model model) {
		LocalDate day = date == null ? SkopjeTime.today(clock) : date;
		List<Departure> departures = runs.on(day)
			.stream()
			.filter(StaffRuns.RunChoice::fromOhrid)
			.map(run -> {
				QuotaService.DepartureSeats seats = quota.seats(run.id(), day);
				return new Departure(run, seats, seats.cancelled() ? cancellations.summary(run.id(), day) : null);
			})
			.toList();
		model.addAttribute("date", day);
		model.addAttribute("canCancel", !day.isBefore(SkopjeTime.today(clock)));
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

	@PostMapping("/staff/departures/cancel")
	String cancel(@RequestParam String run, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@RequestParam(defaultValue = "false") boolean confirmed, @AuthenticationPrincipal StaffUser staff,
			RedirectAttributes redirect) {
		return act(run, date, confirmed, "Потврдете дека поаѓањето навистина нема да тргне.", redirect, () -> {
			if (date.isBefore(SkopjeTime.today(clock))) {
				throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "DATE_PASSED",
						"Past departures can't be cancelled");
			}
			cancellations.cancel(run, date, staff.getUsername());
			return run + " на " + date + " е откажано; онлајн продажбата е затворена. Следно: известете ги патниците.";
		});
	}

	@PostMapping("/staff/departures/notify")
	String notifyPassengers(@RequestParam String run,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@RequestParam(defaultValue = "false") boolean confirmed, @AuthenticationPrincipal StaffUser staff,
			RedirectAttributes redirect) {
		return act(run, date, confirmed, "Потврдете дека патниците треба да добијат е-пошта.", redirect, () -> {
			int sent = cancellations.notifyPassengers(run, date, staff.getUsername());
			return sent == 0 ? "Нема нови патници за известување."
					: "Е-поштата за откажувањето се испраќа до " + sent + (sent == 1 ? " нарачка." : " нарачки.");
		});
	}

	@PostMapping("/staff/departures/restore")
	String restore(@RequestParam String run, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
			@AuthenticationPrincipal StaffUser staff, RedirectAttributes redirect) {
		return act(run, date, true, null, redirect, () -> {
			cancellations.restore(run, date, staff.getUsername());
			return run + " повторно вози. Онлајн продажбата е сè уште затворена: отворете ја со „Зачувај“.";
		});
	}

	/** Checks the departure and the confirmation, does the action, and goes back to the date */
	private String act(String run, LocalDate date, boolean confirmed, String unconfirmed, RedirectAttributes redirect,
			Supplier<String> action) {
		try {
			if (runs.on(date).stream().noneMatch(choice -> choice.id().equals(run) && choice.fromOhrid())) {
				throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "UNKNOWN_RUN", "No such departure from Ohrid");
			}
			if (!confirmed) {
				redirect.addFlashAttribute("error", unconfirmed);
			}
			else {
				redirect.addFlashAttribute("notice", action.get());
			}
		}
		catch (BookingException e) {
			redirect.addFlashAttribute("error", StaffMessages.of(e.code(), e.getMessage()));
		}
		redirect.addAttribute("date", date.toString());
		return "redirect:/staff/departures";
	}

}
