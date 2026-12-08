package mk.galeb.booking.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class OrderIdsTest {

	@Test
	void publicIdIs22UrlSafeCharacters() {
		assertThat(OrderIds.publicId()).hasSize(22).matches("[A-Za-z0-9_-]{22}");
	}

	@Test
	void gatewayOrderIdUsesOnlyUnambiguousLettersAndDigits() {
		assertThat(OrderIds.gatewayOrderId()).hasSize(20).matches("GLB[2-9A-HJKMNP-Z]{17}");
	}

	@Test
	void idsDoNotRepeat() {
		Set<String> ids = new HashSet<>();
		for (int i = 0; i < 10_000; i++) {
			ids.add(OrderIds.publicId());
			ids.add(OrderIds.gatewayOrderId());
		}
		assertThat(ids).hasSize(20_000);
	}

	@Test
	void namesAreTrimmedAndInnerSpacesCollapsed() {
		assertThat(OrderService.normalizeName("  Ana \t  Petrovska ")).isEqualTo("Ana Petrovska");
	}

}
