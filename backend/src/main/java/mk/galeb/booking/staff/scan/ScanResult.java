package mk.galeb.booking.staff.scan;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import mk.galeb.booking.booking.FareType;
import mk.galeb.booking.booking.PassengerType;

/**
 * What the scanner shows for one ticket (docs/online-booking.md §11). Only {@code result} is
 * always there; an unknown or forged code has nothing else.
 *
 * @param leg        "outbound" or "return": the part of the ticket checked
 * @param toName     destination, in Macedonian
 * @param checkId    student or child ticket: the driver asks for proof
 * @param bookedRun  outbound: the run the ticket is for (shown on WRONG_RUN and WRONG_DATE)
 * @param bookedDate outbound: the date the ticket is for
 * @param validFrom  return: first day it can be used
 * @param validUntil return: last day it can be used
 * @param usedAt     ALREADY_USED: when, in North Macedonia's time
 * @param usedRun    ALREADY_USED: on which run
 * @param usedDate   ALREADY_USED: that run's date
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ScanResult(Outcome result, String ticketNo, String name, PassengerType type, FareType fare, String leg,
		String toName, Boolean checkId, String bookedRun, LocalDate bookedDate, LocalDate validFrom,
		LocalDate validUntil, LocalDateTime usedAt, String usedRun, LocalDate usedDate) {

	public enum Outcome {

		/** Board: the coupon is now marked used */
		VALID,
		ALREADY_USED,
		/** The ticket isn't for this bus (another run, the wrong corridor, or no return part) */
		WRONG_RUN,
		/** Right run, another day (or a return used before its first day) */
		WRONG_DATE,
		/** A return past its last day */
		EXPIRED,
		/** Cancelled or refunded */
		VOID,
		/** Not one of our tickets: unreadable, forged or unknown */
		INVALID

	}

	static ScanResult invalid() {
		return new ScanResult(Outcome.INVALID, null, null, null, null, null, null, null, null, null, null, null, null,
				null, null);
	}

	public boolean valid() {
		return result == Outcome.VALID;
	}

}
