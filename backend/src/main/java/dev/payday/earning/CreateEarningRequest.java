package dev.payday.earning;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Body of {@code POST /api/admin/earnings}. The amount is a string on purpose: money never travels as a JSON number
 * (the strict request mapper rejects numbers). Format checks live here; the checks that need the clock, a range or the
 * database ({@code period} window, amount range, note rules, creator exists) are in {@link EarningService}.
 */
public record CreateEarningRequest(
		@NotNull @Positive Long creatorId,
		@NotNull @Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String reference,
		@NotNull @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])") String period,
		@NotNull @Pattern(regexp = "(0|[1-9]\\d{0,6})(\\.\\d{1,2})?") String amount,
		@NotNull @Pattern(regexp = "USD") String currency,
		String note) {
}
