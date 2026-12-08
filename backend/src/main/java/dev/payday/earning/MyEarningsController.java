package dev.payday.earning;

import dev.payday.auth.AuthenticatedUser;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MyEarningsController {

	private static final String CURRENCY = "USD";

	public record MyEarningView(long id, String period, String amount, String currency, EarningStatus status,
			String note, Instant createdAt) {
	}

	public record Totals(String unpaid, String paid, String currency) {
	}

	public record MyEarnings(List<MyEarningView> items, Totals totals) {
	}

	private final EarningRepository earnings;

	public MyEarningsController(EarningRepository earnings) {
		this.earnings = earnings;
	}

	/** The caller's own earnings only: the creator id comes from the verified token, never from the request. */
	@GetMapping("/api/me/earnings")
	MyEarnings mine(@AuthenticationPrincipal AuthenticatedUser user) {
		List<Earning> mine = earnings.findByCreatorId(user.id(),
				Sort.by(Sort.Order.desc("period"), Sort.Order.desc("id")));
		BigDecimal unpaid = BigDecimal.ZERO.setScale(2);
		BigDecimal paid = BigDecimal.ZERO.setScale(2);
		for (Earning e : mine) {
			if (e.getStatus() == EarningStatus.PAID) {
				paid = paid.add(e.getAmount());
			}
			else {
				unpaid = unpaid.add(e.getAmount());
			}
		}
		List<MyEarningView> items = mine.stream()
				.map(e -> new MyEarningView(e.getId(), e.getPeriod(), e.getAmount().toPlainString(), e.getCurrency(),
						e.getStatus(), e.getNote(), e.getCreatedAt()))
				.toList();
		return new MyEarnings(items, new Totals(unpaid.toPlainString(), paid.toPlainString(), CURRENCY));
	}

}
