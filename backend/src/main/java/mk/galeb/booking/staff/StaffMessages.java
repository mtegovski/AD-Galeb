package mk.galeb.booking.staff;

import java.util.Map;

/** Macedonian texts for the error codes staff can run into. */
public final class StaffMessages {

	private static final Map<String, String> TEXTS = Map.ofEntries(
			Map.entry("INVALID_INPUT", "Недостасува или е погрешна вредност во барањето."),
			Map.entry("ORDER_NOT_FOUND", "Нема таква нарачка."),
			Map.entry("TICKET_NOT_FOUND", "Нема таков билет."),
			Map.entry("UNKNOWN_RUN", "Нема такво поаѓање."),
			Map.entry("NOT_ISSUED", "Нарачката нема издадени билети."),
			Map.entry("WRONG_STATUS", "Нарачката не е во состојба за ова дејство (некој веќе ја сменил?)."),
			Map.entry("ALREADY_VOID", "Билетот веќе е поништен."),
			Map.entry("DATE_NOT_ALLOWED", "Може да се скенира само за денес, или за вчерашните ноќни поаѓања."),
			Map.entry("INVALID_EMAIL", "Е-поштата не е во ред."),
			Map.entry("INVALID_CAPACITY", "Бројот на места мора да е од 0 до 99."),
			Map.entry("DEPARTURE_CANCELLED", "Поаѓањето е откажано: нарачката се враќа или пребукира на шалтер, а продажбата останува затворена."),
			Map.entry("ALREADY_CANCELLED", "Поаѓањето е веќе откажано."),
			Map.entry("NOT_CANCELLED", "Поаѓањето не е откажано."),
			Map.entry("PASSENGERS_NOTIFIED", "Патниците се веќе известени за откажувањето, па не може да се врати."),
			Map.entry("DATE_PASSED", "Поаѓањето е во минатото."),
			Map.entry("NOTE_REQUIRED", "Впишете што доби патникот на шалтерот (до 500 знаци)."));

	private StaffMessages() {
	}

	/** The text for {@code code}, or {@code fallback} when there's none */
	public static String of(String code, String fallback) {
		return TEXTS.getOrDefault(code, fallback);
	}

}
