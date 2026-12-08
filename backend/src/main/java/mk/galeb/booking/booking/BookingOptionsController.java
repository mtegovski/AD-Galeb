package mk.galeb.booking.booking;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BookingOptionsController {

	private final BookingOptionsService service;

	BookingOptionsController(BookingOptionsService service) {
		this.service = service;
	}

	/** {@code GET /booking/options?run=R3-1745&to=BEG&date=2026-12-20} */
	@GetMapping("/booking/options")
	BookingOptions options(@RequestParam String run, @RequestParam String to,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		return service.options(run, to, date);
	}

}
