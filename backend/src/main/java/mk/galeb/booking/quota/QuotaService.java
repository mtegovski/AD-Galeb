package mk.galeb.booking.quota;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import mk.galeb.booking.booking.SalesClosedReason;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.config.BookingProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The online seat quota per departure and date. Every online ticket boards in Ohrid, the first
 * stop, so one seat per passenger for the whole run is all there is to count.
 */
@Service
public class QuotaService {

	/** Most online seats for one departure: more than any coach has */
	public static final int MAX_CAPACITY = 99;

	private final QuotaRepository repository;

	private final BookingProperties properties;

	private final Clock clock;

	QuotaService(QuotaRepository repository, BookingProperties properties, Clock clock) {
		this.repository = repository;
		this.properties = properties;
		this.clock = clock;
	}

	/** Seats left and whether the office closed sales, without locking: for showing, not selling */
	public Availability availability(String runId, LocalDate date) {
		QuotaRepository.QuotaRow quota = repository.find(runId, date)
			.orElse(new QuotaRepository.QuotaRow(properties.defaultQuota()));
		int taken = repository.seatsTaken(runId, date, nowUtc());
		return new Availability(Math.max(0, quota.capacity() - taken), quota.salesClosed() || quota.cancelled());
	}

	/** The departure's quota as the office sees it: the seats, those taken, and whether it was changed */
	public DepartureSeats seats(String runId, LocalDate date) {
		Optional<QuotaRepository.QuotaRow> row = repository.find(runId, date);
		QuotaRepository.QuotaRow quota = row.orElse(new QuotaRepository.QuotaRow(properties.defaultQuota()));
		return new DepartureSeats(quota.capacity(), repository.seatsTaken(runId, date, nowUtc()), quota.salesClosed(),
				row.isPresent(), quota.cancelledAt(), quota.cancelledBy());
	}

	/** Whether the office cancelled the departure; without locking, for showing */
	public boolean cancelled(String runId, LocalDate date) {
		return repository.find(runId, date).map(QuotaRepository.QuotaRow::cancelled).orElse(false);
	}

	/**
	 * Takes the departure's seat lock (until the caller's transaction ends) and says whether it is
	 * cancelled. The lock comes before any order row: see {@code LockingTransactions}.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean lockCancelled(String runId, LocalDate date) {
		return repository.lock(runId, date, properties.defaultQuota()).cancelled();
	}

	/** Cancels the departure, which the caller has locked with {@link #lockCancelled} */
	@Transactional(propagation = Propagation.MANDATORY)
	public void markCancelled(String runId, LocalDate date, String by) {
		repository.cancel(runId, date, by, nowUtc());
	}

	/** Takes back the cancellation of the departure the caller has locked; sales stay closed */
	@Transactional(propagation = Propagation.MANDATORY)
	public void clearCancelled(String runId, LocalDate date) {
		repository.restore(runId, date);
	}

	/** Departures cancelled for {@code from} or later, earliest first */
	public List<CancelledDeparture> cancelledFrom(LocalDate from) {
		return repository.cancelledFrom(from)
			.stream()
			.map(run -> new CancelledDeparture(run.runId(), run.date()))
			.toList();
	}

	public record CancelledDeparture(String runId, LocalDate date) {
	}

	/**
	 * The office changes a departure's online seats or closes its online sales (a cancelled bus,
	 * a full coach). Fewer seats than are taken only stops further sales; nobody loses a ticket.
	 *
	 * @throws BookingException {@code INVALID_CAPACITY} outside 0 to {@value #MAX_CAPACITY}, or
	 *                          {@code DEPARTURE_CANCELLED} for opening the sales of a cancelled departure
	 */
	public void change(String runId, LocalDate date, int capacity, boolean salesClosed) {
		if (capacity < 0 || capacity > MAX_CAPACITY) {
			throw new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_CAPACITY",
					"Capacity must be 0 to " + MAX_CAPACITY);
		}
		if (!salesClosed && cancelled(runId, date)) {
			throw new BookingException(HttpStatus.CONFLICT, "DEPARTURE_CANCELLED",
					"The departure is cancelled; its online sales stay closed");
		}
		// The repository keeps a departure cancelled in the meantime closed too
		repository.save(runId, date, capacity, salesClosed);
	}

	/**
	 * Checks that {@code seats} are free and keeps them locked until the caller's transaction ends;
	 * the caller then records the order that holds them. Must run inside a READ COMMITTED
	 * transaction, so the count sees orders committed by whoever held the lock before.
	 *
	 * @throws BookingException {@code SOLD_OUT} or {@code SALES_CLOSED}
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void reserve(String runId, LocalDate date, int seats) {
		QuotaRepository.QuotaRow quota = repository.lock(runId, date, properties.defaultQuota());
		if (quota.salesClosed()) {
			throw closed(SalesClosedReason.SALES_CLOSED, "Online sales for this departure are closed", Map.of());
		}
		int left = quota.capacity() - repository.seatsTaken(runId, date, nowUtc());
		if (seats > left) {
			throw closed(SalesClosedReason.SOLD_OUT, "Not enough seats left online for this departure",
					Map.of("seatsLeft", Math.max(0, left)));
		}
	}

	/**
	 * Takes the departure's seat lock (until the caller's transaction ends) and says whether a paid
	 * order whose hold may have run out still fits: the seats of every other order are counted, its
	 * own are not. The lock comes first, before any order row: see {@code LockingTransactions}.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Room roomForPaidOrder(String runId, LocalDate date, long orderId, int seats) {
		QuotaRepository.QuotaRow quota = repository.lock(runId, date, properties.defaultQuota());
		if (quota.cancelled()) {
			return Room.CANCELLED;
		}
		if (quota.salesClosed()) {
			return Room.SALES_CLOSED;
		}
		int left = quota.capacity() - repository.seatsTakenExcept(runId, date, nowUtc(), orderId);
		return seats <= left ? Room.FITS : Room.FULL;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	private static BookingException closed(SalesClosedReason reason, String message, Map<String, Object> details) {
		return new BookingException(reason.status(), reason.name(), message, details);
	}

	/** Whether a late-paid order still fits on its departure; CANCELLED: never, however paid */
	public enum Room {
		FITS, FULL, SALES_CLOSED, CANCELLED
	}

	/**
	 * @param changed whether the office set this departure's quota (otherwise it's the default)
	 */
	public record DepartureSeats(int capacity, int taken, boolean salesClosed, boolean changed,
			LocalDateTime cancelledAt, String cancelledBy) {

		public boolean cancelled() {
			return cancelledAt != null;
		}

		public int left() {
			return Math.max(0, capacity - taken);
		}

	}

	/** @param seatsLeft online seats still free; @param salesClosed the office closed online sales */
	public record Availability(int seatsLeft, boolean salesClosed) {
	}

}
