package mk.galeb.booking.staff.scan;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.config.BookingProperties;
import mk.galeb.booking.timetable.Run;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * What the scanner keeps on the phone for checking without a connection (docs/online-booking.md
 * §11): for a run from Ohrid, each ticket booked on it, as a hash of the ticket's id and whether it
 * is open, used or void. No names, no ticket numbers, no tokens: the phone can match a QR code it
 * scanned, and nothing else. Runs back to Ohrid have no list (return tickets are open-dated).
 */
@Service
class OfflineLists {

	/** The phone's copy of a run's tickets */
	enum State {

		OPEN, USED, VOID

	}

	/**
	 * @param listed   false for a run with no list (one back to Ohrid): tickets is empty
	 * @param complete no ticket can be added any more: online sales have closed and no paid order
	 *                 waits for its tickets. Until then a ticket missing from the list may be new.
	 * @param tickets  {@link #key} of the ticket's QR code → its state on this run
	 */
	record OfflineList(String run, LocalDate date, Instant at, boolean listed, boolean complete,
			Map<String, State> tickets) {
	}

	private final ScanService scans;

	private final ScanRepository repository;

	private final ManifestRepository manifests;

	private final Timetable timetable;

	private final BookingProperties properties;

	private final Clock clock;

	OfflineLists(ScanService scans, ScanRepository repository, ManifestRepository manifests, Timetable timetable,
			BookingProperties properties, Clock clock) {
		this.scans = scans;
		this.repository = repository;
		this.manifests = manifests;
		this.timetable = timetable;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * @throws BookingException {@code UNKNOWN_RUN}, or {@code DATE_NOT_ALLOWED} for a date that
	 *                          can't be scanned now ({@link ScanService#scannable})
	 */
	OfflineList of(String runId, LocalDate date) {
		Run run = timetable.run(runId)
			.orElseThrow(() -> new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "UNKNOWN_RUN", "No such run"));
		if (!scans.scannable(run, date)) {
			throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "DATE_NOT_ALLOWED",
					"Lists are for the departures that can be scanned now");
		}
		Instant now = clock.instant();
		if (!scans.fromOhrid(run)) {
			return new OfflineList(runId, date, now, false, false, Map.of());
		}
		Map<String, State> tickets = new LinkedHashMap<>();
		for (ScanRepository.ListedTicket ticket : repository.outboundOf(runId, date)) {
			tickets.put(key(ticket.token()), ticket.voided() ? State.VOID : ticket.used() ? State.USED : State.OPEN);
		}
		Instant salesClose = SkopjeTime.at(date, run.departure()).minus(properties.salesCutoff()).toInstant();
		boolean complete = !now.isBefore(salesClose) && manifests.paidWithoutTickets(runId, date) == 0;
		return new OfflineList(runId, date, now, true, complete, tickets);
	}

	/**
	 * A QR code's key in the list: SHA-256 of its ticket id part, the first 16 bytes in base64url.
	 * The same as offline.js's listKey. It identifies a ticket only to someone who holds its code.
	 */
	static String key(String token) {
		String idPart = token.split("\\.")[1];
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(idPart.getBytes(StandardCharsets.US_ASCII));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(hash, 16));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

}
