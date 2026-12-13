package mk.galeb.booking.staff.scan;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.timetable.Route;
import mk.galeb.booking.timetable.Run;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The printable passenger list of a run and date (also {@code ?format=json}), a fallback for
 * drivers without a phone. Without a run, only the picker.
 */
@Controller
class ManifestController {

	private final ManifestRepository repository;

	private final StaffRuns runs;

	private final ScanService scans;

	private final Timetable timetable;

	private final Clock clock;

	ManifestController(ManifestRepository repository, StaffRuns runs, ScanService scans, Timetable timetable,
			Clock clock) {
		this.repository = repository;
		this.runs = runs;
		this.scans = scans;
		this.timetable = timetable;
		this.clock = clock;
	}

	@GetMapping(path = "/staff/manifest", params = "format=json", produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Manifest> json(@RequestParam String run,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		return ResponseEntity.ok(manifest(run, date));
	}

	@GetMapping("/staff/manifest")
	String page(@RequestParam(required = false) String run,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Model model) {
		LocalDate day = date == null ? SkopjeTime.today(clock) : date;
		model.addAttribute("date", day);
		model.addAttribute("runs", runs.on(day));
		model.addAttribute("selectedRun", run);
		if (run != null && !run.isBlank()) {
			model.addAttribute("manifest", manifest(run, day));
		}
		return "staff/manifest";
	}

	Manifest manifest(String runId, LocalDate date) {
		Run run = timetable.run(runId)
			.orElseThrow(() -> new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "UNKNOWN_RUN", "No such run"));
		StaffRuns.RunChoice choice = runs.on(date).stream()
			.filter(candidate -> candidate.id().equals(runId))
			.findFirst()
			.orElseThrow(() -> new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "UNKNOWN_RUN", "No such run"));
		boolean fromOhrid = scans.fromOhrid(run);
		List<ManifestRepository.Row> rows = fromOhrid ? repository.outbound(runId, date)
				: repository.returnsUsed(runId, date);
		Route route = timetable.routeOf(run);
		// Off the bus in stop order, then by name
		Comparator<Manifest.Passenger> order = Comparator
			.comparingInt((Manifest.Passenger passenger) -> route.indexOf(passenger.toCity()))
			.thenComparing(Manifest.Passenger::name);
		List<Manifest.Passenger> passengers = rows.stream()
			.map(row -> new Manifest.Passenger(row.ticketNo(), row.name(), row.type(), row.fare(), row.toCity(),
					timetable.cityName(row.toCity(), SiteLocale.MK), row.voided(),
					row.usedAt() == null ? null
							: row.usedAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(SkopjeTime.ZONE).toLocalDateTime()))
			.sorted(fromOhrid ? order : Comparator.comparing(Manifest.Passenger::scannedAt))
			.toList();
		return new Manifest(choice, passengers, fromOhrid ? repository.paidWithoutTickets(runId, date) : 0);
	}

}
