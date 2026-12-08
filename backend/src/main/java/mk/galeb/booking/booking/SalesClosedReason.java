package mk.galeb.booking.booking;

import org.springframework.http.HttpStatus;

/** Why a departure can't be booked online right now; also the API's error code. */
public enum SalesClosedReason {

	/** Too close to departure (or already left) */
	CUTOFF_PASSED(HttpStatus.GONE),
	/** Before today or further ahead than the booking window */
	OUT_OF_WINDOW(HttpStatus.GONE),
	/** A day without service, or after the published timetable ends */
	NO_SERVICE(HttpStatus.GONE),
	/** The online quota for this departure is used up */
	SOLD_OUT(HttpStatus.CONFLICT),
	/** The office closed online sales for this departure */
	SALES_CLOSED(HttpStatus.GONE);

	private final HttpStatus status;

	SalesClosedReason(HttpStatus status) {
		this.status = status;
	}

	public HttpStatus status() {
		return status;
	}

}
