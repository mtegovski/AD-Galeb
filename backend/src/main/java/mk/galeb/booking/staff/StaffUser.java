package mk.galeb.booking.staff;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * A signed-in staff member. Carries the account's id, which is recorded on every ticket the
 * person checks ({@code ticket_coupons.used_by_staff_id}).
 */
public final class StaffUser implements UserDetails, CredentialsContainer {

	private final int id;

	private final String username;

	private final StaffRole role;

	private final boolean active;

	/** The account's {@code credentials_version} when this was loaded: a session is only good while it matches */
	private final int credentialsVersion;

	private String passwordHash;

	public StaffUser(int id, String username, String passwordHash, StaffRole role, boolean active,
			int credentialsVersion) {
		this.id = id;
		this.username = username;
		this.passwordHash = passwordHash;
		this.role = role;
		this.active = active;
		this.credentialsVersion = credentialsVersion;
	}

	public int id() {
		return id;
	}

	public StaffRole role() {
		return role;
	}

	int credentialsVersion() {
		return credentialsVersion;
	}

	public boolean isAdmin() {
		return role == StaffRole.ADMIN;
	}

	@Override
	public String getUsername() {
		return username;
	}

	@Override
	public String getPassword() {
		return passwordHash;
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		return List.of(new SimpleGrantedAuthority(role.authority()));
	}

	@Override
	public boolean isEnabled() {
		return active;
	}

	/** The hash isn't kept in the session after sign-in */
	@Override
	public void eraseCredentials() {
		passwordHash = null;
	}

}
