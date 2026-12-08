package mk.galeb.booking.booking;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** How a discounted child price is turned into whole denars. */
public enum ChildRounding {

	/** Round half up to a whole denar: 1350.5 → 1351 */
	NONE {
		@Override
		public int round(BigDecimal price) {
			return price.setScale(0, RoundingMode.HALF_UP).intValueExact();
		}
	},

	/** Up to the next 10 denars: 1351 → 1360, 1350 → 1350 */
	UP_TO_10 {
		@Override
		public int round(BigDecimal price) {
			return toTens(price, RoundingMode.CEILING);
		}
	},

	/** To the nearest 10 denars, halves up: 1345 → 1350, 1344 → 1340 */
	NEAREST_10 {
		@Override
		public int round(BigDecimal price) {
			return toTens(price, RoundingMode.HALF_UP);
		}
	};

	public abstract int round(BigDecimal price);

	private static int toTens(BigDecimal price, RoundingMode mode) {
		return price.movePointLeft(1).setScale(0, mode).movePointRight(1).intValueExact();
	}

}
