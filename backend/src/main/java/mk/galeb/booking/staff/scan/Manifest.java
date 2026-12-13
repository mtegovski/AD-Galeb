package mk.galeb.booking.staff.scan;

import java.time.LocalDateTime;
import java.util.List;

import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;

/**
 * The passenger list of one run and date: for a run from Ohrid, everyone booked on it; for a run
 * back to Ohrid, the return tickets scanned on it so far.
 *
 * @param paidWithoutTickets passengers who paid but whose tickets aren't issued yet (the office
 *                           is checking the order): they may come with a receipt instead
 */
public record Manifest(StaffRuns.RunChoice run, List<Passenger> passengers, int paidWithoutTickets) {

	/**
	 * @param toCity    destination id, e.g. "SKPBIT"
	 * @param toName    destination, in Macedonian
	 * @param scannedAt in North Macedonia's time; null until scanned
	 */
	public record Passenger(String ticketNo, String name, PassengerType type, FareType fare, String toCity, String toName,
			boolean voided, LocalDateTime scannedAt) {

		public boolean checkId() {
			return type != PassengerType.ADULT;
		}

	}

	/** Valid tickets on the list */
	public long valid() {
		return passengers.stream().filter(passenger -> !passenger.voided()).count();
	}

	public long scanned() {
		return passengers.stream().filter(passenger -> !passenger.voided() && passenger.scannedAt() != null).count();
	}

}
