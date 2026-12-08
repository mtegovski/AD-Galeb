package mk.galeb.booking.timetable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Loads {@code timetable.json}, written by {@code npm run export-timetable} from the website's
 * data, once at startup. The application doesn't start if the file is missing or inconsistent.
 */
@Configuration(proxyBeanMethods = false)
public class TimetableLoader {

	private static final Logger log = LoggerFactory.getLogger(TimetableLoader.class);

	static final String RESOURCE = "timetable.json";

	@Bean
	Timetable timetable(JsonMapper jsonMapper) {
		try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
			Timetable timetable = load(in, jsonMapper);
			log.info("Timetable loaded: {} routes, {} departures", timetable.routes().size(), timetable.runs().size());
			return timetable;
		}
		catch (IOException e) {
			throw new UncheckedIOException("Cannot read " + RESOURCE, e);
		}
	}

	public static Timetable load(InputStream in, JsonMapper jsonMapper) {
		return jsonMapper.readValue(in, TimetableJson.class).toTimetable();
	}

	/** The file's layout, as the export script writes it */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record TimetableJson(Map<String, CityNames> cities, BoardingPointJson ohridBoarding, List<RouteJson> routes,
			List<RunJson> runs) {

		Timetable toTimetable() {
			return new Timetable(cities, routes.stream().map(RouteJson::toRoute).toList(),
					runs.stream().map(RunJson::toRun).toList(), ohridBoarding == null ? null : ohridBoarding.toBoardingPoint());
		}

	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record BoardingPointJson(double lat, double lng, CityNames label) {

		BoardingPoint toBoardingPoint() {
			return new BoardingPoint(lat, lng, label);
		}

	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record RouteJson(String id, String name, List<Stop> stops, Map<String, FareJson> prices) {

		Route toRoute() {
			Map<String, Fare> fares = new LinkedHashMap<>();
			prices.forEach((key, fare) -> fares.put(key, fare.toFare()));
			return new Route(id, name, stops, fares);
		}

	}

	/** Field names as in the website's {@code TicketPrice}; monthly passes are not sold online */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record FareJson(@JsonProperty("oneWayTicketMKD") Integer oneWayMkd,
			@JsonProperty("returnTicketMKD") Integer returnMkd,
			@JsonProperty("studentTicketMKD") Integer studentReturnMkd,
			@JsonProperty("oneWayTicketRSD") Integer oneWayRsd,
			@JsonProperty("returnTicketRSD") Integer returnRsd) {

		Fare toFare() {
			if (oneWayMkd == null) {
				throw new IllegalStateException("Fare without a one-way price");
			}
			return new Fare(oneWayMkd, returnMkd, studentReturnMkd, oneWayRsd, returnRsd);
		}

	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record RunJson(String id, String routeId, String departureTimeLocal) {

		Run toRun() {
			return new Run(id, routeId, LocalTime.parse(departureTimeLocal));
		}

	}

}
