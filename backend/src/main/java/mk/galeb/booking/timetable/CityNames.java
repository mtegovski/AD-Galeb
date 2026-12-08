package mk.galeb.booking.timetable;

import mk.galeb.booking.common.SiteLocale;

/** A place's name in each of the site's languages. */
public record CityNames(String mk, String en, String sr) {

	public String in(SiteLocale locale) {
		return switch (locale) {
			case MK -> mk;
			case EN -> en;
			case SR -> sr;
		};
	}

}
