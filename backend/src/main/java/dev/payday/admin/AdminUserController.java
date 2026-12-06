package dev.payday.admin;

import dev.payday.user.Role;
import dev.payday.user.UserRepository;
import dev.payday.util.EmailMasker;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN only: enforced by the {@code /api/admin/**} rule in {@code SecurityConfig}. */
@RestController
public class AdminUserController {

	public record AdminUserView(long id, String email, Role role, Instant createdAt) {
	}

	private final UserRepository users;

	public AdminUserController(UserRepository users) {
		this.users = users;
	}

	@GetMapping("/api/admin/users")
	List<AdminUserView> list() {
		return users.findAll(Sort.by("id"))
				.stream()
				.map(u -> new AdminUserView(u.getId(), EmailMasker.mask(u.getEmail()), u.getRole(), u.getCreatedAt()))
				.toList();
	}

}
