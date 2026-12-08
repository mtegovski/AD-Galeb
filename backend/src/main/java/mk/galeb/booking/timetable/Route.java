package mk.galeb.booking.timetable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A line with its stops in travel order and the fares it sells, keyed "FROM-TO" (e.g.
 * "OHR-SKP"). A route sells only the fares listed, even between two of its stops.
 */
public record Route(String id, String name, List<Stop> stops, Map<String, Fare> prices) {

	public Route {
		stops = List.copyOf(stops);
		prices = Map.copyOf(prices);
	}

	public static String fareKey(String fromCityId, String toCityId) {
		return fromCityId + "-" + toCityId;
	}

	public Stop firstStop() {
		return stops.getFirst();
	}

	/** Position of the city on this route, or -1 when the route doesn't stop there */
	public int indexOf(String cityId) {
		for (int i = 0; i < stops.size(); i++) {
			if (stops.get(i).cityId().equals(cityId)) {
				return i;
			}
		}
		return -1;
	}

	public Optional<Stop> stop(String cityId) {
		int index = indexOf(cityId);
		return index < 0 ? Optional.empty() : Optional.of(stops.get(index));
	}

	/** The fare from one city to another, if this route goes from the first to the second and sells it */
	public Optional<Fare> fare(String fromCityId, String toCityId) {
		int from = indexOf(fromCityId);
		int to = indexOf(toCityId);
		if (from < 0 || to < 0 || from >= to) {
			return Optional.empty();
		}
		return Optional.ofNullable(prices.get(fareKey(fromCityId, toCityId)));
	}

}
