package mk.galeb.booking.timetable;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import mk.galeb.booking.common.SiteLocale;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/**
 * The exported timetable, checked against the fares and departures in docs/online-booking.md §3–4.
 * If a price changes on the website, this test shows it, so the spec and the backend stay in step.
 */
class TimetableTest {

	static Timetable timetable;

	@BeforeAll
	static void load() throws IOException {
		try (InputStream in = new ClassPathResource(TimetableLoader.RESOURCE).getInputStream()) {
			timetable = TimetableLoader.load(in, JsonMapper.builder().build());
		}
	}

	@Test
	void eightDailyDeparturesLeaveFromOhrid() {
		List<String> fromOhrid = timetable.runs().stream().filter(timetable::departsFromOhrid).map(Run::id).toList();

		assertThat(fromOhrid).containsExactly("R1-0530", "R1-1045", "R1-1500", "R1-1900", "R3-1745", "R5-1530",
				"R7-0600", "R9-1000");
	}

	@Test
	void ohridIsTheFirstStopAtTheRunsDepartureTime() {
		timetable.runs().stream().filter(timetable::departsFromOhrid).forEach(run -> {
			Stop first = timetable.routeOf(run).firstStop();
			assertThat(first.cityId()).isEqualTo(Timetable.OHRID);
			assertThat(first.departureOffsetMin()).isZero();
		});
	}

	@ParameterizedTest(name = "OHR → {0}")
	@CsvSource(nullValues = "-", textBlock = """
			# to,     one-way, return, student return, international
			RES,      310,     500,    310,            false
			BIT,      420,     670,    420,            false
			PRI,      630,     1000,   630,            false
			KAV,      820,     1300,   820,            false
			VEL,      950,     1450,   950,            false
			STI,      1000,    1600,   1000,           false
			KOC,      1100,    1720,   1100,           false
			KIC,      420,     550,    -,              false
			GOS,      500,     790,    -,              false
			TET,      610,     880,    -,              false
			SKP,      950,     1350,   950,            false
			SKPBIT,   1050,    -,      1050,           false
			KUM,      1100,    -,      -,              false
			VRA,      1800,    3200,   -,              true
			LES,      1800,    3200,   -,              true
			NIS,      1800,    3200,   -,              true
			JAG,      2700,    4700,   -,              true
			BEG,      2700,    4700,   -,              true
			""")
	void ohridFares(String to, int oneWay, Integer returnPrice, Integer studentReturn, boolean international) {
		Fare fare = ohridFare(to).orElseThrow();

		assertThat(fare.oneWayMkd()).isEqualTo(oneWay);
		assertThat(fare.returnMkd()).isEqualTo(returnPrice);
		assertThat(fare.studentReturnMkd()).isEqualTo(studentReturn);
		assertThat(fare.international()).isEqualTo(international);
	}

	@Test
	void skopjeViaBitolaIsSoldAsSkpbitNotSkp() {
		Route r5 = timetable.route("R5");

		assertThat(r5.fare("OHR", "SKP")).isEmpty();
		assertThat(r5.fare("OHR", "SKPBIT")).isPresent();
	}

	@Test
	void faresOnlyRunForwards() {
		Route r1 = timetable.route("R1");

		assertThat(r1.fare("OHR", "SKP")).isPresent();
		assertThat(r1.fare("SKP", "OHR")).isEmpty();
	}

	@Test
	void skopjeReturnViaKichevoComesBackOnR2AndR4Only() {
		List<String> routes = timetable.routes().stream()
			.filter(route -> route.prices().containsKey(Route.fareKey("SKP", "OHR")))
			.map(Route::id)
			.toList();

		assertThat(routes).containsExactly("R2", "R4");
	}

	@Test
	void runDepartureTimes() {
		assertThat(timetable.run("R3-1745")).map(Run::departure).contains(LocalTime.of(17, 45));
		assertThat(timetable.run("R99-0000")).isEmpty();
	}

	@Test
	void cityNamesInEachLanguage() {
		assertThat(timetable.cityName("BEG", SiteLocale.MK)).isEqualTo("Белград");
		assertThat(timetable.cityName("BEG", SiteLocale.EN)).isEqualTo("Belgrade");
		assertThat(timetable.cityName("BEG", SiteLocale.SR)).isEqualTo("Београд");
		assertThat(timetable.cityName("SKPBIT", SiteLocale.EN)).isEqualTo("Skopje");
	}

	private static Optional<Fare> ohridFare(String to) {
		return timetable.routes().stream().map(route -> route.fare(Timetable.OHRID, to)).flatMap(Optional::stream)
			.findFirst();
	}

}
