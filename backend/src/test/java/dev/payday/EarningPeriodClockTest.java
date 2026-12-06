package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.payday.earning.CreateEarningRequest;
import dev.payday.earning.EarningRepository;
import dev.payday.earning.EarningService;
import dev.payday.error.ApiException;
import dev.payday.error.ErrorCode;
import dev.payday.user.User;
import dev.payday.user.UserRepository;
import dev.payday.user.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The newest allowed period is the current month in UTC, read from the injected clock. No database: the period check
 * happens before any repository call, and the accepted cases use stubbed repositories.
 */
class EarningPeriodClockTest {

	private static EarningService serviceAt(String instant) {
		Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
		UserRepository users = mock(UserRepository.class);
		User creator = mock(User.class);
		when(creator.getId()).thenReturn(7L);
		when(creator.getFirebaseUid()).thenReturn("creator-uid");
		when(users.findById(7L)).thenReturn(Optional.of(creator));
		EarningRepository earnings = mock(EarningRepository.class);
		when(earnings.findByCreatorIdAndReference(7L, "r")).thenReturn(Optional.empty());
		when(earnings.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
		return new EarningService(earnings, users, new UserService(users, clock, ""), clock);
	}

	private static CreateEarningRequest requestFor(String period) {
		return new CreateEarningRequest(7L, "r", period, "1.00", "USD", null);
	}

	private static void assertPeriodAccepted(EarningService service, String period) {
		assertThat(service.create(1L, requestFor(period)).created()).as(period).isTrue();
	}

	private static void assertPeriodRejected(EarningService service, String period) {
		assertThatThrownBy(() -> service.create(1L, requestFor(period))).as(period)
				.isInstanceOfSatisfying(ApiException.class, e -> {
					assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
					assertThat(e.field()).isEqualTo("period");
				});
	}

	@Test
	void lastNanosecondOfJanuaryUtcStillAllowsJanuaryButNotFebruary() {
		EarningService service = serviceAt("2026-01-31T23:59:59.999999999Z");

		assertPeriodAccepted(service, "2026-01");
		assertPeriodRejected(service, "2026-02");
	}

	@Test
	void firstInstantOfFebruaryUtcAllowsFebruaryButNotMarch() {
		EarningService service = serviceAt("2026-02-01T00:00:00Z");

		assertPeriodAccepted(service, "2026-02");
		assertPeriodRejected(service, "2026-03");
	}

	@Test
	void theEarliestAllowedPeriodIsJanuary2020() {
		EarningService service = serviceAt("2026-02-01T00:00:00Z");

		assertPeriodAccepted(service, "2020-01");
		assertPeriodRejected(service, "2019-12");
	}

}
