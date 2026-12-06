package dev.payday.user;

import dev.payday.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

	public record MeResponse(long id, String email, Role role) {
	}

	/** The caller, from the verified token only. The caller's own email is shown unmasked. */
	@GetMapping("/api/me")
	MeResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
		return new MeResponse(user.id(), user.email(), user.role());
	}

}
