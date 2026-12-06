package dev.payday.earning;

import dev.payday.error.ApiException;
import dev.payday.error.ErrorCode;
import dev.payday.user.Role;
import dev.payday.user.User;
import dev.payday.user.UserRepository;
import dev.payday.user.UserService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Records earnings. Not one transaction on purpose (same pattern as {@code UserService.syncFromToken}): when two
 * identical requests race, the loser's insert fails on the {@code (creator_id, reference)} unique key in its own
 * transaction and we re-read the winner's row in a new one, so exactly one row exists.
 */
@Service
public class EarningService {

	/** {@code created} is false when the request was a replay of an earlier identical one. */
	public record Result(Earning earning, boolean created) {
	}

	/** Earlier periods are treated as input mistakes (demo project). */
	static final YearMonth EARLIEST_PERIOD = YearMonth.of(2020, 1);
	static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000.00");
	private static final int NOTE_MAX_CODE_POINTS = 200;

	private final EarningRepository earnings;
	private final UserRepository users;
	private final UserService userService;
	private final Clock clock;

	public EarningService(EarningRepository earnings, UserRepository users, UserService userService, Clock clock) {
		this.earnings = earnings;
		this.users = users;
		this.userService = userService;
		this.clock = clock;
	}

	public Result create(long adminId, CreateEarningRequest request) {
		// Field format is already checked by Bean Validation (the amount has at most 2 decimals, so setScale cannot round).
		BigDecimal amount = new BigDecimal(request.amount()).setScale(2);
		if (amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "amount");
		}
		YearMonth period = YearMonth.parse(request.period());
		if (period.isBefore(EARLIEST_PERIOD) || period.isAfter(YearMonth.now(clock))) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "period");
		}
		String note = normalizeNote(request.note());

		User creator = users.findById(request.creatorId())
				.filter(u -> userService.roleFor(u.getFirebaseUid()) == Role.CREATOR)
				.orElseThrow(() -> new ApiException(ErrorCode.CREATOR_NOT_FOUND));
		Earning candidate = new Earning(creator.getId(), request.reference(), request.period(), amount,
				request.currency(), note, adminId, clock.instant());

		Earning existing = earnings.findByCreatorIdAndReference(creator.getId(), request.reference()).orElse(null);
		if (existing == null) {
			try {
				return new Result(earnings.saveAndFlush(candidate), true);
			}
			catch (DataIntegrityViolationException duplicate) {
				existing = earnings.findByCreatorIdAndReference(creator.getId(), request.reference())
						.orElseThrow(() -> duplicate);
			}
		}
		if (!existing.sameContentAs(candidate)) {
			throw new ApiException(ErrorCode.EARNING_CONFLICT);
		}
		return new Result(existing, false);
	}

	/** Trims; blank becomes null; at most 200 code points (MySQL counts characters); no control characters. */
	private static String normalizeNote(String note) {
		if (note == null) {
			return null;
		}
		String trimmed = note.strip();
		if (trimmed.isEmpty()) {
			return null;
		}
		if (trimmed.codePointCount(0, trimmed.length()) > NOTE_MAX_CODE_POINTS
				|| trimmed.codePoints().anyMatch(Character::isISOControl)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "note");
		}
		return trimmed;
	}

}
