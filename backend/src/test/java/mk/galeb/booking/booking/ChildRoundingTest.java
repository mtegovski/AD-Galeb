package mk.galeb.booking.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ChildRoundingTest {

	@ParameterizedTest(name = "{0} {1} → {2}")
	@CsvSource(textBlock = """
			NONE,        1350,   1350
			NONE,        1350.5, 1351
			NONE,        1350.4, 1350
			UP_TO_10,    1350,   1350
			UP_TO_10,    1351,   1360
			UP_TO_10,    1359.5, 1360
			UP_TO_10,    155,    160
			NEAREST_10,  1344,   1340
			NEAREST_10,  1345,   1350
			NEAREST_10,  1350,   1350
			""")
	void rounds(ChildRounding rounding, BigDecimal price, int expected) {
		assertThat(rounding.round(price)).isEqualTo(expected);
	}

}
