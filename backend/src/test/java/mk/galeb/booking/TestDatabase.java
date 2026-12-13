package mk.galeb.booking;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Empties the booking tables between database tests, children first. */
public final class TestDatabase {

	private TestDatabase() {
	}

	public static void clean(JdbcClient jdbc) {
		for (String table : new String[] { "offline_scans", "ticket_coupons", "tickets", "email_log", "payment_events",
				"order_passengers", "orders", "run_quota", "staff_users" }) {
			jdbc.sql("DELETE FROM " + table).update();
		}
	}

}
