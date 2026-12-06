package dev.payday.earning;

/** Body of {@code POST /api/admin/earnings}. The amount is a string on purpose: money never travels as a JSON number. */
public record CreateEarningRequest(Long creatorId, String reference, String period, String amount, String currency,
		String note) {
}
