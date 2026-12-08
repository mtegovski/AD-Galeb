package mk.galeb.booking.timetable;

import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** A broken export must stop the application from starting, not sell wrong tickets. */
class TimetableValidationTest {

	static final List<Stop> STOPS = List.of(new Stop("OHR", 0, 0), new Stop("KIC", 60, 60), new Stop("SKP", 180, 180));

	static final Fare FARE = new Fare(950, 1350, null, null, null);

	@Test
	void consistentTimetable() {
		assertThatNoException().isThrownBy(() -> timetable(
				new Route("R1", "OHR – SKP", STOPS, Map.of("OHR-SKP", FARE)),
				new Run("R1-0530", "R1", LocalTime.of(5, 30))));
	}

	@Test
	void runWithUnknownRoute() {
		assertThatIllegalStateException()
			.isThrownBy(() -> timetable(new Route("R1", "OHR – SKP", STOPS, Map.of()),
					new Run("R2-0800", "R2", LocalTime.of(8, 0))))
			.withMessageContaining("unknown route R2");
	}

	@Test
	void fareAgainstTheDirectionOfTravel() {
		assertThatIllegalStateException()
			.isThrownBy(() -> timetable(new Route("R1", "OHR – SKP", STOPS, Map.of("SKP-OHR", FARE)),
					new Run("R1-0530", "R1", LocalTime.of(5, 30))))
			.withMessageContaining("SKP-OHR");
	}

	@Test
	void fareForACityNotOnTheRoute() {
		assertThatIllegalStateException()
			.isThrownBy(() -> timetable(new Route("R1", "OHR – SKP", STOPS, Map.of("OHR-BEG", FARE)),
					new Run("R1-0530", "R1", LocalTime.of(5, 30))))
			.withMessageContaining("OHR-BEG");
	}

	@Test
	void stopTimesOutOfOrder() {
		List<Stop> stops = List.of(new Stop("OHR", 0, 0), new Stop("KIC", 60, 60), new Stop("SKP", 30, 30));
		assertThatIllegalStateException()
			.isThrownBy(() -> timetable(new Route("R1", "OHR – SKP", stops, Map.of()),
					new Run("R1-0530", "R1", LocalTime.of(5, 30))))
			.withMessageContaining("out of order");
	}

	@Test
	void duplicateRunIds() {
		Route route = new Route("R1", "OHR – SKP", STOPS, Map.of());
		Run run = new Run("R1-0530", "R1", LocalTime.of(5, 30));
		assertThatIllegalStateException()
			.isThrownBy(() -> new Timetable(Map.of(), List.of(route), List.of(run, run), null))
			.withMessageContaining("Duplicate run");
	}

	private static Timetable timetable(Route route, Run run) {
		return new Timetable(Map.of(), List.of(route), List.of(run), null);
	}

}
