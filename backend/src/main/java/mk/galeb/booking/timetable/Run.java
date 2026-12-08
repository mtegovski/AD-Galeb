package mk.galeb.booking.timetable;

import java.time.LocalTime;

/**
 * One daily departure of a route, e.g. "R1-0530".
 *
 * @param departure local time (Europe/Skopje) the bus leaves the route's first stop
 */
public record Run(String id, String routeId, LocalTime departure) {
}
