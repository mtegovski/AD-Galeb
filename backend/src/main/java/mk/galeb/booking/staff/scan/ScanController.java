package mk.galeb.booking.staff.scan;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.staff.StaffUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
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

	private final OfflineLists lists;

	ScanController(ScanService scans, StaffRuns runs, OfflineLists lists) {
		this.scans = scans;
		this.runs = runs;
		this.lists = lists;
	}

	/**
	 * @param token     the QR code's content, or the ticket number typed in
	 * @param scanId    the phone's id for this scan (a UUID), the same when it sends it again
	 * @param scannedAt when the phone scanned, only for a scan it queued without a connection
	 */
	record ScanRequest(@NotBlank @Size(max = 200) String token, @NotBlank @Size(max = 16) String run,
			@NotNull LocalDate date,
			@Pattern(regexp = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String scanId,
			Instant scannedAt) {
	}

	@PostMapping(path = "/staff/scan", consumes = MediaType.APPLICATION_JSON_VALUE,
			produces = MediaType.APPLICATION_JSON_VALUE)
	ScanResult scan(@Valid @RequestBody ScanRequest request, @AuthenticationPrincipal StaffUser staff) {
		if (request.scannedAt() != null && request.scanId() == null) {
			throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_INPUT",
					"A queued scan needs its scanId");
		}
		return scans.scan(request.token(), request.run(), request.date(), staff.id(),
				new ScanService.Origin(request.scanId(), request.scannedAt()));
	}

	/** The departure's tickets for checking without a connection: hashes and states, no names */
	@GetMapping(path = "/staff/scan/list", produces = MediaType.APPLICATION_JSON_VALUE)
	OfflineLists.OfflineList list(@RequestParam @Size(max = 16) String run,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		return lists.of(run, date);
	}

	@GetMapping(path = "/staff/runs", produces = MediaType.APPLICATION_JSON_VALUE)
	List<StaffRuns.RunChoice> runs(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		return runs.on(date);
	}

}
