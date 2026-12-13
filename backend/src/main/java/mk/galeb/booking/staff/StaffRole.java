package mk.galeb.booking.staff;

/** What a staff account may do. Stored by name in {@code staff_users.role}. */
public enum StaffRole {

	/** Checks tickets and sees passenger lists */
	DRIVER,
	/** Also searches orders, resends, refunds, voids tickets and changes seat quotas */
	ADMIN;

	/** The Spring Security authority, e.g. "ROLE_ADMIN" */
	public String authority() {
		return "ROLE_" + name();
	}

}
