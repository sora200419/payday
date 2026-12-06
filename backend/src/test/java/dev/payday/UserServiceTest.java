package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;

import dev.payday.user.Role;
import dev.payday.user.User;
import dev.payday.user.UserRepository;
import dev.payday.user.UserService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** {@link UserService} against MySQL: first-login race, allowlist re-check, email updates. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class UserServiceTest {

	@Autowired
	UserRepository users;

	@Autowired
	Clock clock;

	private long rowsFor(String uid) {
		return users.findAll().stream().filter(u -> u.getFirebaseUid().equals(uid)).count();
	}

	/**
	 * Forces the race deterministically: both threads look the uid up, see nothing, and only then insert. One insert
	 * hits the unique key; that caller must re-read and return the winner's row.
	 */
	@Test
	void concurrentFirstLoginCreatesOneRowAndBothCallersGetIt() throws Exception {
		String uid = "race-" + UUID.randomUUID();
		CyclicBarrier bothLookedUp = new CyclicBarrier(2);
		ThreadLocal<Boolean> lookedUp = ThreadLocal.withInitial(() -> false);
		UserRepository racing = (UserRepository) Proxy.newProxyInstance(UserRepository.class.getClassLoader(),
				new Class<?>[] { UserRepository.class }, (proxy, method, args) -> {
					Object result;
					try {
						result = method.invoke(users, args);
					}
					catch (InvocationTargetException e) {
						throw e.getCause();
					}
					if (method.getName().equals("findByFirebaseUid") && !lookedUp.get()) {
						lookedUp.set(true);
						bothLookedUp.await(10, TimeUnit.SECONDS);
					}
					return result;
				});
		UserService service = new UserService(racing, clock, "");

		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<User> a = pool.submit(() -> service.syncFromToken(uid, "race@example.com"));
			Future<User> b = pool.submit(() -> service.syncFromToken(uid, "race@example.com"));
			User userA = a.get(30, TimeUnit.SECONDS);
			User userB = b.get(30, TimeUnit.SECONDS);

			assertThat(userA.getId()).isNotNull().isEqualTo(userB.getId());
			assertThat(rowsFor(uid)).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void roleFollowsTheAllowlistOnEveryCall() {
		String uid = "promote-" + UUID.randomUUID();
		UserService asAdmin = new UserService(users, clock, " other , " + uid + " ");
		UserService removed = new UserService(users, clock, "other");

		User promoted = asAdmin.syncFromToken(uid, "p@example.com");
		assertThat(promoted.getRole()).isEqualTo(Role.ADMIN);

		User demoted = removed.syncFromToken(uid, "p@example.com");
		assertThat(demoted.getId()).isEqualTo(promoted.getId());
		assertThat(demoted.getRole()).isEqualTo(Role.CREATOR);
		assertThat(users.findByFirebaseUid(uid)).get().extracting(User::getRole).isEqualTo(Role.CREATOR);
	}

	@Test
	void emptyAllowlistMakesEveryoneCreator() {
		UserService service = new UserService(users, clock, "");
		assertThat(service.roleFor("")).isEqualTo(Role.CREATOR);
		assertThat(service.syncFromToken("plain-" + UUID.randomUUID(), null).getRole()).isEqualTo(Role.CREATOR);
	}

	@Test
	void emailChangeIsStoredWithTheClockTime() {
		String uid = "email-" + UUID.randomUUID();
		UserService first = new UserService(users, Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
				"");
		UserService later = new UserService(users, Clock.fixed(Instant.parse("2026-02-01T00:00:00Z"), ZoneOffset.UTC),
				"");

		first.syncFromToken(uid, "old@example.com");
		User updated = later.syncFromToken(uid, "new@example.com");

		User stored = users.findByFirebaseUid(uid).orElseThrow();
		assertThat(stored.getEmail()).isEqualTo("new@example.com");
		assertThat(stored.getCreatedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
		assertThat(stored.getUpdatedAt()).isEqualTo(Instant.parse("2026-02-01T00:00:00Z"));
		assertThat(updated.getId()).isEqualTo(stored.getId());
	}

}
