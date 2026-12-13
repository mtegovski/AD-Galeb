package mk.galeb.booking.staff;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code staff_users} table. Usernames are stored in lower case. */
@Repository
class StaffUserRepository {

	private final JdbcClient jdbc;

	StaffUserRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Optional<StaffUser> findByUsername(String username) {
		return jdbc.sql("SELECT id, username, password_hash, role, active FROM staff_users WHERE username = ?")
			.param(username)
			.query((rs, row) -> new StaffUser(rs.getInt("id"), rs.getString("username"),
					rs.getString("password_hash"), StaffRole.valueOf(rs.getString("role")), rs.getBoolean("active")))
			.optional();
	}

	/**
	 * Creates the account, or gives an existing one this password and role and turns it back on.
	 *
	 * @return whether the account is new
	 */
	boolean save(String username, String passwordHash, StaffRole role) {
		int changed = jdbc.sql("""
				INSERT INTO staff_users (username, password_hash, role, active) VALUES (?, ?, ?, TRUE) AS new
				ON DUPLICATE KEY UPDATE password_hash = new.password_hash, role = new.role, active = TRUE""")
			.params(username, passwordHash, role.name())
			.update();
		// MySQL counts 1 for an insert and 2 for a changed row (the new hash always differs)
		return changed == 1;
	}

	/** @return whether the account exists */
	boolean deactivate(String username) {
		if (findByUsername(username).isEmpty()) {
			return false;
		}
		jdbc.sql("UPDATE staff_users SET active = FALSE WHERE username = ?").param(username).update();
		return true;
	}

}
