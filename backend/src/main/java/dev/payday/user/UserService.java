package dev.payday.user;

import java.time.Clock;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Keeps the users table in step with verified Firebase tokens.
 *
 * <p>The role is decided here on every authenticated request from the {@code ADMIN_FIREBASE_UIDS} allowlist, never
 * from the request: removing a UID from the list demotes that account on its next request.
 */
@Service
public class UserService {

	private final UserRepository users;
	private final Clock clock;
	private final Set<String> adminUids;

	public UserService(UserRepository users, Clock clock, @Value("${payday.admin-uids:}") String adminUids) {
		this.users = users;
		this.clock = clock;
		this.adminUids = Arrays.stream(adminUids.split(","))
				.map(String::trim)
				.filter(uid -> !uid.isEmpty())
				.collect(Collectors.toUnmodifiableSet());
	}

	public Role roleFor(String firebaseUid) {
		return adminUids.contains(firebaseUid) ? Role.ADMIN : Role.CREATOR;
	}

	/**
	 * Returns the row for this Firebase account, creating it on first sight. Not one transaction on purpose: when two
	 * first requests race, the losing insert fails on the unique key in its own transaction and we re-read the winner's
	 * row, so exactly one row exists and both callers get the same id.
	 */
	public User syncFromToken(String firebaseUid, String email) {
		Role role = roleFor(firebaseUid);
		User user = users.findByFirebaseUid(firebaseUid).orElse(null);
		if (user == null) {
			try {
				return users.saveAndFlush(new User(firebaseUid, email, role, clock.instant()));
			}
			catch (DataIntegrityViolationException duplicate) {
				user = users.findByFirebaseUid(firebaseUid).orElseThrow(() -> duplicate);
			}
		}
		if (user.getRole() != role || !Objects.equals(user.getEmail(), email)) {
			user.update(email, role, clock.instant());
			user = users.save(user);
		}
		return user;
	}

}
