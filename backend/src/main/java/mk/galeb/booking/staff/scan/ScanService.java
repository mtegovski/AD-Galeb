package mk.galeb.booking.staff.scan;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.staff.scan.ScanResult.Outcome;
import mk.galeb.booking.ticket.TicketTokenSigner;
import mk.galeb.booking.timetable.Route;
import mk.galeb.booking.timetable.Run;
import mk.galeb.booking.timetable.Timetable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Decides whether a ticket may board a run on a date, and if so marks that part of it used
 * (docs/online-booking.md §11):
 * <ul>
 * <li>On a run from Ohrid (its route starts in Ohrid) the outbound part is checked: the ticket's
 * own run and date.</li>
 * <li>On a run back to Ohrid (its route ends there) the open return part is checked: the run's route
 * must sell the fare from the ticket's destination to Ohrid (a Skopje ticket via Kičevo can't come
 * back via Bitola), within the return's dates.</li>
 * </ul>
 * The date is the run's date: the day it left its first stop, also for overnight runs scanned
 * after midnight (only those may be scanned for yesterday).
 */
@Service
public class ScanService {

	private static final Logger log = LoggerFactory.getLogger(ScanService.class);

	/** A ticket number as typed: with or without "GL", in any case, with stray spaces or dashes */
	private static final Pattern TICKET_NO = Pattern.compile("(GL)?[2-9A-HJKMNP-Z]{8}");

	private final ScanRepository repository;

	private final TicketTokenSigner signer;

	private final Timetable timetable;

	private final Clock clock;

	ScanService(ScanRepository repository, TicketTokenSigner signer, Timetable timetable, Clock clock) {
		this.repository = repository;
		this.signer = signer;
		this.timetable = timetable;
		this.clock = clock;
	}

	/** Whether passengers on this run use the outbound part of their ticket (the run leaves Ohrid) */
	public boolean fromOhrid(Run run) {
		return timetable.departsFromOhrid(run);
	}

	/** Whether passengers on this run use the return part (the run ends in Ohrid) */
	public boolean toOhrid(Run run) {
		Route route = timetable.routeOf(run);
		return route.stops().getLast().cityId().equals(Timetable.OHRID);
	}

	/**
	 * The dates a scan may be for: today, and yesterday only for an overnight run still on the road.
	 * A scanner page left open from yesterday can't check today's tickets against yesterday's date.
	 */
	public boolean scannable(Run run, LocalDate date) {
		return scannable(run, date, SkopjeTime.today(clock));
	}

	private boolean scannable(Run run, LocalDate date, LocalDate day) {
		return date.equals(day) || (date.equals(day.minusDays(1)) && overnight(run));
	}

	/** Whether the run reaches its last stop the next day (e.g. Belgrade 21:30 → Ohrid) */
	public boolean overnight(Run run) {
		int arrival = run.departure().toSecondOfDay() / 60 + timetable.routeOf(run).stops().getLast().arrivalOffsetMin();
		return arrival >= 24 * 60;
	}

	/** How old a scan made offline may be when it reaches the server */
	static final Duration OFFLINE_MAX_AGE = Duration.ofHours(36);

	/** A phone's clock may run this far ahead of the server's */
	static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

	/**
	 * How a scan reached the server.
	 *
	 * @param scanId    the phone's id for the scan, so the same scan sent twice uses the coupon once;
	 *                  null from callers that have none
	 * @param scannedAt when the phone scanned, for a scan queued offline; null for a live scan
	 */
	public record Origin(String scanId, Instant scannedAt) {

		public static final Origin LIVE = new Origin(null, null);

		boolean offline() {
			return scannedAt != null;
		}

	}

	/** {@link #scan(String, String, LocalDate, int, Origin)} for a live scan without an id */
	public ScanResult scan(String code, String runId, LocalDate date, int staffId) {
		return scan(code, runId, date, staffId, Origin.LIVE);
	}

	/**
	 * Checks the ticket and, when valid, marks it used on this run and date. A scan made offline is
	 * judged as of when it was made (the coupon's use is dated then), and recorded with its result:
	 * the passenger has usually ridden by the time it arrives.
	 *
	 * @param code    the QR code's content, or a ticket number typed by hand
	 * @param staffId who scanned, recorded with the coupon
	 * @throws BookingException {@code UNKNOWN_RUN}, or {@code DATE_NOT_ALLOWED} for a date other
	 *                          than the scan's day or the day before it, or an offline scan older
	 *                          than {@link #OFFLINE_MAX_AGE} or dated in the future, or
	 *                          {@code INVALID_INPUT} for an offline scan of anything but a QR code
	 */
	public ScanResult scan(String code, String runId, LocalDate date, int staffId, Origin origin) {
		if (origin.offline() && (code == null || !code.strip().startsWith("G1."))) {
			// The phone queues only QR codes, whose signature it checked: a typed number with a past
			// time would only widen which departures can be marked used
			throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_INPUT",
					"Only a QR code is scanned without a connection");
		}
		Run run = timetable.run(runId)
			.orElseThrow(() -> new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "UNKNOWN_RUN", "No such run"));
		Instant now = clock.instant();
		Instant scannedAt = origin.offline() ? origin.scannedAt() : now;
		// A phone clock a little ahead never dates a use in the future
		LocalDateTime usedAt = LocalDateTime.ofInstant(scannedAt.isAfter(now) ? now : scannedAt, ZoneOffset.UTC);
		if (scannedAt.isAfter(now.plus(CLOCK_SKEW)) || scannedAt.isBefore(now.minus(OFFLINE_MAX_AGE))
				|| !scannable(run, date, LocalDate.ofInstant(scannedAt, SkopjeTime.ZONE))) {
			if (origin.offline()) {
				// The passenger has likely ridden on it: the office hears of it all the same
				repository.recordOffline(origin.scanId(), staffId, runId, date, usedAt,
						LocalDateTime.ofInstant(now, ZoneOffset.UTC), "DATE_NOT_ALLOWED",
						find(code).map(ScanRepository.Ticket::ticketNo).orElse(null));
			}
			throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "DATE_NOT_ALLOWED",
					"Tickets are checked for the scan's day, and the day before's overnight runs");
		}

		Optional<ScanRepository.Ticket> found = find(code);
		ScanResult result = found.map(ticket -> check(ticket, run, date, staffId, origin, usedAt))
			.orElseGet(ScanResult::invalid);
		log.info("{}can of {} on {} {}: {}", origin.offline() ? "Offline s" : "S",
				found.map(ScanRepository.Ticket::ticketNo).orElse("an unknown code"), runId, date, result.result());
		if (origin.offline()) {
			repository.recordOffline(origin.scanId(), staffId, runId, date, usedAt,
					LocalDateTime.ofInstant(now, ZoneOffset.UTC), result.result().name(),
					found.map(ScanRepository.Ticket::ticketNo).orElse(null));
		}
		return result;
	}

	private Optional<ScanRepository.Ticket> find(String code) {
		if (code == null) {
			return Optional.empty();
		}
		String trimmed = code.strip();
		if (trimmed.startsWith("G1.")) {
			// The signature first: a forged token never reaches the database
			return signer.isGenuine(trimmed) ? repository.byToken(trimmed) : Optional.empty();
		}
		String typed = trimmed.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
		if (!TICKET_NO.matcher(typed).matches()) {
			return Optional.empty();
		}
		return repository.byTicketNo(typed.startsWith("GL") && typed.length() == 10 ? typed : "GL" + typed);
	}

	private ScanResult check(ScanRepository.Ticket ticket, Run run, LocalDate date, int staffId, Origin origin,
			LocalDateTime usedAt) {
		if (ticket.voided()) {
			return result(ticket, Outcome.VOID, null);
		}
		if (fromOhrid(run)) {
			ScanRepository.Coupon outbound = repository.coupon(ticket.id(), "outbound").orElseThrow();
			if (!run.id().equals(outbound.runId())) {
				return result(ticket, Outcome.WRONG_RUN, outbound);
			}
			if (!date.equals(outbound.travelDate())) {
				return result(ticket, Outcome.WRONG_DATE, outbound);
			}
			return use(ticket, outbound, run, date, staffId, origin, usedAt);
		}
		if (toOhrid(run)) {
			Optional<ScanRepository.Coupon> back = repository.coupon(ticket.id(), "return");
			if (ticket.fare() != FareType.RETURN || back.isEmpty()) {
				return result(ticket, Outcome.WRONG_RUN, repository.coupon(ticket.id(), "outbound").orElse(null));
			}
			ScanRepository.Coupon coupon = back.get();
			if (timetable.routeOf(run).fare(ticket.toCity(), Timetable.OHRID).isEmpty()) {
				return result(ticket, Outcome.WRONG_RUN, coupon);
			}
			if (date.isBefore(coupon.validFrom())) {
				return result(ticket, Outcome.WRONG_DATE, coupon);
			}
			if (date.isAfter(coupon.validUntil())) {
				return result(ticket, Outcome.EXPIRED, coupon);
			}
			return use(ticket, coupon, run, date, staffId, origin, usedAt);
		}
		return result(ticket, Outcome.WRONG_RUN, null);
	}

	private ScanResult use(ScanRepository.Ticket ticket, ScanRepository.Coupon coupon, Run run, LocalDate date,
			int staffId, Origin origin, LocalDateTime usedAt) {
		if (coupon.used()) {
			return replayOf(coupon, origin) ? result(ticket, Outcome.VALID, coupon)
					: result(ticket, Outcome.ALREADY_USED, coupon);
		}
		if (repository.markUsed(coupon.id(), usedAt, run.id(), date, staffId, origin.scanId(), origin.offline())) {
			return result(ticket, Outcome.VALID, coupon);
		}
		// Another phone marked it a moment ago, or this same scan arrived twice at once; or the
		// ticket was voided (refunded, cancelled by the passenger) while this scan waited
		ScanRepository.Coupon now = repository.coupon(ticket.id(), coupon.leg()).orElseThrow();
		if (!now.used()) {
			return result(ticket, Outcome.VOID, null);
		}
		return result(ticket, replayOf(now, origin) ? Outcome.VALID : Outcome.ALREADY_USED, now);
	}

	/** The coupon was used by this very scan, sent again because its answer never reached the phone */
	private static boolean replayOf(ScanRepository.Coupon coupon, Origin origin) {
		return origin.scanId() != null && origin.scanId().equals(coupon.usedScanId());
	}

	private ScanResult result(ScanRepository.Ticket ticket, Outcome outcome, ScanRepository.Coupon coupon) {
		boolean outbound = coupon != null && coupon.leg().equals("outbound");
		boolean back = coupon != null && coupon.leg().equals("return");
		boolean showUse = outcome == Outcome.ALREADY_USED && coupon != null;
		return new ScanResult(outcome, ticket.ticketNo(), ticket.name(), ticket.type(), ticket.fare(),
				coupon == null ? null : coupon.leg(), timetable.cityName(ticket.toCity(), SiteLocale.MK),
				ticket.type() != PassengerType.ADULT, outbound ? coupon.runId() : null,
				outbound ? coupon.travelDate() : null, back ? coupon.validFrom() : null,
				back ? coupon.validUntil() : null,
				showUse ? coupon.usedAt().atOffset(ZoneOffset.UTC).atZoneSameInstant(SkopjeTime.ZONE).toLocalDateTime()
						: null,
				showUse ? coupon.usedRunId() : null, showUse ? coupon.usedTravelDate() : null);
	}

}
