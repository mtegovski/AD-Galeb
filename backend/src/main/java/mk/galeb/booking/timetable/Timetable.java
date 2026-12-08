package mk.galeb.booking.timetable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import mk.galeb.booking.common.SiteLocale;

/**
 * Routes, departures and fares, as on the website (exported from
 * {@code src/app/data/trip-selector.data.ts}). Immutable, and checked for consistency when built.
 */
public final class Timetable {

	public static final String OHRID = "OHR";

	private final Map<String, CityNames> cities;

	private final Map<String, Route> routes;

	private final Map<String, Run> runs;

	private final BoardingPoint ohridBoarding;

	public Timetable(Map<String, CityNames> cities, List<Route> routes, List<Run> runs, BoardingPoint ohridBoarding) {
		this.cities = Map.copyOf(cities);
		this.routes = index(routes, Route::id, "route");
		this.runs = index(runs, Run::id, "run");
		this.ohridBoarding = ohridBoarding;
		validate();
	}

	public Optional<Run> run(String runId) {
		return Optional.ofNullable(runs.get(runId));
	}

	/** All departures, in timetable order */
	public List<Run> runs() {
		return List.copyOf(runs.values());
	}

	public Route route(String routeId) {
		Route route = routes.get(routeId);
		if (route == null) {
			throw new IllegalArgumentException("Unknown route: " + routeId);
		}
		return route;
	}

	public Route routeOf(Run run) {
		return route(run.routeId());
	}

	/** All routes, in timetable order */
	public List<Route> routes() {
		return List.copyOf(routes.values());
	}

	/** Whether the departure starts in Ohrid, which is what online booking sells */
	public boolean departsFromOhrid(Run run) {
		return routeOf(run).firstStop().cityId().equals(OHRID);
	}

	/** The city's name in the given language, or its id when the timetable has no name for it */
	public String cityName(String cityId, SiteLocale locale) {
		CityNames names = cities.get(cityId);
		return names == null ? cityId : names.in(locale);
	}

	/** Where passengers board in Ohrid; empty until the company confirms it */
	public Optional<BoardingPoint> ohridBoarding() {
		return Optional.ofNullable(ohridBoarding);
	}

	private void validate() {
		List<String> problems = new ArrayList<>();
		for (Run run : runs.values()) {
			if (!routes.containsKey(run.routeId())) {
				problems.add("Run " + run.id() + " uses unknown route " + run.routeId());
			}
		}
		for (Route route : routes.values()) {
			if (route.stops().size() < 2) {
				problems.add("Route " + route.id() + " has fewer than two stops");
				continue;
			}
			int previous = -1;
			for (Stop stop : route.stops()) {
				if (stop.arrivalOffsetMin() < previous || stop.departureOffsetMin() < stop.arrivalOffsetMin()) {
					problems.add("Route " + route.id() + " has stop times out of order at " + stop.cityId());
				}
				previous = stop.departureOffsetMin();
			}
			for (String key : route.prices().keySet()) {
				String[] cities = key.split("-", -1);
				if (cities.length != 2 || route.fare(cities[0], cities[1]).isEmpty()) {
					problems.add("Route " + route.id() + " has fare " + key + " that doesn't follow its stops");
				}
			}
		}
		if (!problems.isEmpty()) {
			throw new IllegalStateException("Invalid timetable:\n  " + String.join("\n  ", problems));
		}
	}

	private static <T> Map<String, T> index(List<T> items, Function<T, String> id, String kind) {
		Map<String, T> byId = new LinkedHashMap<>();
		for (T item : items) {
			if (byId.putIfAbsent(id.apply(item), item) != null) {
				throw new IllegalStateException("Duplicate " + kind + " id: " + id.apply(item));
			}
		}
		return Collections.unmodifiableMap(byId);
	}

}
