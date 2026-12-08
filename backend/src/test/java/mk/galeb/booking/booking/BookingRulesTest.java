package mk.galeb.booking.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import mk.galeb.booking.TestProperties;
import mk.galeb.booking.common.BookingException;
import mk.galeb.booking.common.SkopjeTime;
import mk.galeb.booking.timetable.Fare;
import mk.galeb.booking.timetable.Timetable;
import mk.galeb.booking.timetable.TimetableLoader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/** Which departures can be sold online, and at what price (docs/online-booking.md §4). */
class BookingRulesTest {

	static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

	static Timetable timetable;

	@BeforeAll
	static void load() throws IOException {
		try (InputStream in = new ClassPathResource("timetable.json").getInputStream()) {
			timetable = TimetableLoader.load(in, JsonMapper.builder().build());
		}
	}

	/** Rules with the clock at {@code time} in Ohrid */
	static BookingRules rulesAt(LocalDateTime time, TestProperties properties) {
		Clock clock = Clock.fixed(time.atZone(SkopjeTime.ZONE).toInstant(), SkopjeTime.ZONE);
		return new BookingRules(timetable, properties.build(), clock);
	}

	static BookingRules rules() {
		return rulesAt(TODAY.atTime(10, 0), TestProperties.builder());
	}

	@Nested
	class Departures {

		@Test
		void findsTheTripFromOhrid() {
			Departure departure = rules().departure("R3-1745", "BEG", TODAY.plusDays(5));

			assertThat(departure.route().id()).isEqualTo("R3");
			assertThat(departure.toCityId()).isEqualTo("BEG");
			assertThat(departure.fare().international()).isTrue();
			assertThat(departure.departureAt()).isEqualTo(SkopjeTime.at(TODAY.plusDays(5), LocalTime.of(17, 45)));
		}

		@Test
		void arrivalAfterMidnightIsOnTheNextDay() {
			// 17:45 + 10 h 45 min
			Departure departure = rules().departure("R3-1745", "BEG", TODAY.plusDays(5));

			assertThat(departure.arrivalTime()).isEqualTo(LocalTime.of(4, 30));
			assertThat(departure.arrivalDayOffset()).isEqualTo(1);
		}

		@Test
		void skopjeOnTheRoutesViaBitolaIsSoldAsSkopjeViaBitola() {
			Departure viaBitola = rules().departure("R5-1530", "SKP", TODAY.plusDays(1));
			Departure direct = rules().departure("R1-0530", "SKP", TODAY.plusDays(1));

			assertThat(viaBitola.toCityId()).isEqualTo("SKPBIT");
			assertThat(viaBitola.fare().oneWayMkd()).isEqualTo(1050);
			assertThat(direct.toCityId()).isEqualTo("SKP");
			assertThat(direct.fare().oneWayMkd()).isEqualTo(950);
		}

		@ParameterizedTest(name = "{0} to {1}")
		@CsvSource({
				"R2-0800, OHR",   // runs towards Ohrid
				"R4-2130, OHR",
				"R7-0600, BEG",   // the run doesn't go there
				"R1-0530, BIT",
				"R9-9999, BIT",   // unknown run
				"R1-0530, OHR" })
		void refusesWhatIsNotSoldFromOhrid(String run, String to) {
			assertThatThrownBy(() -> rules().departure(run, to, TODAY.plusDays(1)))
				.isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.code()).isEqualTo("NOT_BOOKABLE"));
		}

	}

	@Nested
	class SalesWindow {

		Departure departureOn(BookingRules rules, LocalDate date) {
			return rules.departure("R3-1745", "BEG", date);
		}

		@Test
		void openFromTodayToTheEndOfTheWindow() {
			BookingRules rules = rules();

			assertThat(rules.closedReason(departureOn(rules, TODAY))).isEmpty();
			assertThat(rules.closedReason(departureOn(rules, TODAY.plusDays(60)))).isEmpty();
		}

		@Test
		void closedBeforeTodayAndAfterTheWindow() {
			BookingRules rules = rules();

			assertThat(rules.closedReason(departureOn(rules, TODAY.minusDays(1))))
				.contains(SalesClosedReason.OUT_OF_WINDOW);
			assertThat(rules.closedReason(departureOn(rules, TODAY.plusDays(61))))
				.contains(SalesClosedReason.OUT_OF_WINDOW);
		}

		@Test
		void closedOnDaysWithoutService() {
			LocalDate christmas = LocalDate.of(2027, 1, 7);
			BookingRules rules = rulesAt(TODAY.atTime(10, 0), TestProperties.builder().closedDates(christmas));

			assertThat(rules.closedReason(departureOn(rules, christmas))).contains(SalesClosedReason.NO_SERVICE);
			assertThat(rules.closedReason(departureOn(rules, christmas.plusDays(1)))).isEmpty();
		}

		@Test
		void closedAfterThePublishedTimetableEnds() {
			BookingRules rules = rulesAt(TODAY.atTime(10, 0),
					TestProperties.builder().serviceUntil(TODAY.plusDays(10)));

			assertThat(rules.closedReason(departureOn(rules, TODAY.plusDays(10)))).isEmpty();
			assertThat(rules.closedReason(departureOn(rules, TODAY.plusDays(11))))
				.contains(SalesClosedReason.NO_SERVICE);
		}

		@Test
		void closesAnHourBeforeDeparture() {
			BookingRules justBefore = rulesAt(TODAY.atTime(16, 44, 59), TestProperties.builder());
			BookingRules atCutoff = rulesAt(TODAY.atTime(16, 45), TestProperties.builder());

			assertThat(justBefore.closedReason(departureOn(justBefore, TODAY))).isEmpty();
			assertThat(atCutoff.closedReason(departureOn(atCutoff, TODAY)))
				.contains(SalesClosedReason.CUTOFF_PASSED);
		}

		@Test
		void requireSalesOpenUsesTheReasonAsErrorCode() {
			BookingRules rules = rules();

			assertThatThrownBy(() -> rules.requireSalesOpen(departureOn(rules, TODAY.minusDays(1))))
				.isInstanceOfSatisfying(BookingException.class,
						e -> assertThat(e.code()).isEqualTo("OUT_OF_WINDOW"));
		}

	}

	@Nested
	class Prices {

		Fare fare(String run, String to) {
			return rules().departure(run, to, TODAY.plusDays(1)).fare();
		}

		@ParameterizedTest(name = "{0} to {1}: {2} {3} = {4}")
		@CsvSource({
				"R1-0530, SKP,    adult,   one_way, 950",
				"R1-0530, SKP,    adult,   return,  1350",
				"R1-0530, SKP,    student, return,  950",
				"R5-1530, SKP,    student, return,  1050",
				"R3-1745, BEG,    adult,   one_way, 2700",
				"R3-1745, BEG,    adult,   return,  4700",
				"R3-1745, BEG,    child,   one_way, 1350",
				"R3-1745, BEG,    child,   return,  2350",
				"R3-1745, NIS,    child,   one_way, 900" })
		void sellsAtTheTimetablePrice(String run, String to, String type, String fareType, int price) {
			assertThat(rules().price(fare(run, to), PassengerType.fromCode(type), FareType.fromCode(fareType)))
				.isEqualTo(price);
		}

		@ParameterizedTest(name = "{0} to {1}: {2} {3}")
		@CsvSource({
				"R1-0530, SKP, student, one_way",  // students only buy return tickets
				"R3-1745, BEG, student, return",   // no student fare to Serbia
				"R1-0530, SKP, child,   one_way",  // child fares only to Serbia
				"R5-1530, SKP, adult,   return",   // no return fare via Bitola
				"R3-1745, KUM, adult,   return" })
		void refusesTicketsTheFareDoesNotSell(String run, String to, String type, String fareType) {
			assertThatThrownBy(
					() -> rules().price(fare(run, to), PassengerType.fromCode(type), FareType.fromCode(fareType)))
				.isInstanceOfSatisfying(BookingException.class,
						e -> assertThat(e.code()).isEqualTo("TYPE_NOT_AVAILABLE"));
		}

		@Test
		void childPriceIsTheAdultPriceLessTheDiscountRounded() {
			BookingRules rules = rulesAt(TODAY.atTime(10, 0),
					TestProperties.builder().childDiscount("0.5").childRounding(ChildRounding.UP_TO_10));

			assertThat(rules.childPrice(1050)).isEqualTo(530);
			assertThat(rules.childPrice(2700)).isEqualTo(1350);
		}

		@Test
		void childDiscountIsTheShareTakenOff() {
			BookingRules rules = rulesAt(TODAY.atTime(10, 0),
					TestProperties.builder().childDiscount("0.3").childRounding(ChildRounding.NONE));

			assertThat(rules.childPrice(1000)).isEqualTo(700);
		}

		@Test
		void fareTableListsWhatIsSold() {
			FareTable domestic = rules().fares(fare("R1-0530", "SKP"));
			FareTable serbia = rules().fares(fare("R3-1745", "BEG"));

			assertThat(domestic.adult()).isEqualTo(new FareTable.Prices(950, 1350));
			assertThat(domestic.student()).isEqualTo(new FareTable.Prices(null, 950));
			assertThat(domestic.child()).isNull();
			assertThat(serbia.student()).isNull();
			assertThat(serbia.child()).isEqualTo(new FareTable.Prices(1350, 2350));
		}

		@Test
		void returnPartStaysValidForTheConfiguredDays() {
			assertThat(rules().returnValidUntil(TODAY)).isEqualTo(TODAY.plusDays(30));
		}

	}

}
