package dev.payday.earning;

import dev.payday.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN only: enforced by the {@code /api/admin/**} rule in {@code SecurityConfig}. */
@RestController
public class AdminEarningController {

	public record AdminEarningView(long id, long creatorId, String reference, String period, String amount,
			String currency, EarningStatus status, String note, long createdBy, Instant createdAt) {

		static AdminEarningView of(Earning e) {
			return new AdminEarningView(e.getId(), e.getCreatorId(), e.getReference(), e.getPeriod(),
					e.getAmount().toPlainString(), e.getCurrency(), e.getStatus(), e.getNote(), e.getCreatedBy(),
					e.getCreatedAt());
		}

	}

	public record AdminEarnings(List<AdminEarningView> items) {
	}

	private final EarningService service;
	private final EarningRepository earnings;

	public AdminEarningController(EarningService service, EarningRepository earnings) {
		this.service = service;
		this.earnings = earnings;
	}

	/** 201 for a new earning, 200 when the same request was already recorded. */
	@PostMapping("/api/admin/earnings")
	ResponseEntity<AdminEarningView> create(@AuthenticationPrincipal AuthenticatedUser admin,
			@Valid @RequestBody CreateEarningRequest request) {
		EarningService.Result result = service.create(admin.id(), request);
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.body(AdminEarningView.of(result.earning()));
	}

	@GetMapping("/api/admin/earnings")
	AdminEarnings list(@RequestParam(required = false) Long creatorId) {
		Sort byId = Sort.by("id");
		List<Earning> found = creatorId == null ? earnings.findAll(byId) : earnings.findByCreatorId(creatorId, byId);
		return new AdminEarnings(found.stream().map(AdminEarningView::of).toList());
	}

}
