package mk.galeb.booking.timetable;

/**
 * Prices between two cities on a route, in whole denars (or dinars). A null price means that
 * ticket is not sold on this fare.
 *
 * @param oneWayMkd        adult one-way; always present
 * @param returnMkd        adult return
 * @param studentReturnMkd student ticket, which is always a return ticket
 * @param oneWayRsd        one-way in Serbian dinars, for information only (lines to Serbia)
 * @param returnRsd        return in Serbian dinars, for information only
 */
public record Fare(int oneWayMkd, Integer returnMkd, Integer studentReturnMkd, Integer oneWayRsd, Integer returnRsd) {

	/** Lines to Serbia, recognised by their dinar price; children get a discount only on these */
	public boolean international() {
		return oneWayRsd != null;
	}

}
