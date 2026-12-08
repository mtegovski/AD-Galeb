package mk.galeb.booking.timetable;

/**
 * A city on a route, with minutes from the route's start.
 *
 * @param cityId             e.g. "OHR", or "SKPBIT" for Skopje on the routes via Bitola
 * @param arrivalOffsetMin   minutes from the route's start to arriving here
 * @param departureOffsetMin minutes from the route's start to leaving here
 */
public record Stop(String cityId, int arrivalOffsetMin, int departureOffsetMin) {
}
