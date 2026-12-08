package mk.galeb.booking.timetable;

/** Where passengers board, for tickets and emails. {@code label} may be null. */
public record BoardingPoint(double lat, double lng, CityNames label) {
}
