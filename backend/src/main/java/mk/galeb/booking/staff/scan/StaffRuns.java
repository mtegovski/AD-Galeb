package mk.galeb.booking.staff.scan;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import mk.galeb.booking.common.SiteLocale;
import mk.galeb.booking.timetable.Route;
import mk.galeb.booking.timetable.Run;
import mk.galeb.booking.timetable.Timetable;
import org.springframework.stereotype.Component;

/** The departures staff pick from: every run from Ohrid and back to it, by departure time. */
@Component
public class StaffRuns {

	private final Timetable timetable;

	private final ScanService scans;

	StaffRuns(Timetable timetable, ScanService scans) {
		this.timetable = timetable;
		this.scans = scans;
	}

	/**
	 * @param fromOhrid passengers board with the outbound part; otherwise the run goes back to
	 *                  Ohrid and they board with the return part
	 * @param label     e.g. "05:30 Охрид – Скопје (R1-0530)"
	 */
	public record RunChoice(String id, LocalDate date, LocalTime departure, String from, String to, boolean fromOhrid,
			String label) {
	}

	public List<RunChoice> on(LocalDate date) {
		return runs().map(run -> choice(run, date)).toList();
	}

	/** Runs that left on {@code date} and are still on the road after midnight */
	public List<RunChoice> overnightFrom(LocalDate date) {
		return runs().filter(scans::overnight).map(run -> choice(run, date)).toList();
	}

	private Stream<Run> runs() {
		return timetable.runs()
			.stream()
			.filter(run -> scans.fromOhrid(run) || scans.toOhrid(run))
			.sorted(Comparator.comparing(Run::departure).thenComparing(Run::id));
	}

	private RunChoice choice(Run run, LocalDate date) {
		Route route = timetable.routeOf(run);
		String from = timetable.cityName(route.firstStop().cityId(), SiteLocale.MK);
		String to = timetable.cityName(route.stops().getLast().cityId(), SiteLocale.MK);
		return new RunChoice(run.id(), date, run.departure(), from, to, scans.fromOhrid(run),
				run.departure() + " " + from + " – " + to + " (" + run.id() + ")");
	}

}
