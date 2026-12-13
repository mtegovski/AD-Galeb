package mk.galeb.booking.staff.scan;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import mk.galeb.booking.staff.StaffUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The scanner page's calls: the departures to pick from, and checking a ticket. */
@RestController
class ScanController {

	private final ScanService scans;

	private final StaffRuns runs;

	ScanController(ScanService scans, StaffRuns runs) {
		this.scans = scans;
		this.runs = runs;
	}

	/**
	 * @param token the QR code's content, or the ticket number typed in
	 */
	record ScanRequest(@NotBlank @Size(max = 200) String token, @NotBlank @Size(max = 16) String run,
			@NotNull LocalDate date) {
	}

	@PostMapping(path = "/staff/scan", consumes = MediaType.APPLICATION_JSON_VALUE,
			produces = MediaType.APPLICATION_JSON_VALUE)
	ScanResult scan(@Valid @RequestBody ScanRequest request, @AuthenticationPrincipal StaffUser staff) {
		return scans.scan(request.token(), request.run(), request.date(), staff.id());
	}

	@GetMapping(path = "/staff/runs", produces = MediaType.APPLICATION_JSON_VALUE)
	List<StaffRuns.RunChoice> runs(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		return runs.on(date);
	}

}
