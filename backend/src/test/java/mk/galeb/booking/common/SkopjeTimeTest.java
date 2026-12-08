package mk.galeb.booking.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class SkopjeTimeTest {

	@Test
	void lateEveningUtcIsAlreadyTomorrowInSkopje() {
		// 22:30 UTC in summer is 00:30 the next day in Skopje (UTC+2)
		Clock clock = Clock.fixed(Instant.parse("2027-07-14T22:30:00Z"), ZoneOffset.UTC);

		assertThat(SkopjeTime.today(clock)).isEqualTo(LocalDate.of(2027, 7, 15));
	}

	@Test
	void winterAndSummerOffsets() {
		assertThat(SkopjeTime.at(LocalDate.of(2026, 12, 20), LocalTime.of(17, 45)).toInstant())
			.isEqualTo(Instant.parse("2026-12-20T16:45:00Z"));
		assertThat(SkopjeTime.at(LocalDate.of(2027, 7, 20), LocalTime.of(17, 45)).toInstant())
			.isEqualTo(Instant.parse("2027-07-20T15:45:00Z"));
	}

}
