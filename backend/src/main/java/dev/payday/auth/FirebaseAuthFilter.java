package dev.payday.auth;

import dev.payday.error.ApiError;
import dev.payday.error.ErrorCode;
import dev.payday.user.User;
import dev.payday.user.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns {@code Authorization: Bearer <Firebase ID token>} into an authenticated principal.
 *
 * <ul>
 * <li>No Authorization header: the request goes on anonymous; the authorization rules then answer 401 for
 * {@code /api/**}.</li>
 * <li>A header that is not exactly one {@code Bearer <token>}: 401 UNAUTHENTICATED, before any verification.</li>
 * <li>A token the verifier rejects: 401 with its code; verifier unavailable: 503 AUTH_UNAVAILABLE.</li>
 * </ul>
 * Identity comes only from the verified token: body, query parameters and other headers are never read here.
 *
 * <p>Built by {@code SecurityConfig}, deliberately not a bean, so Boot does not also register it as a servlet filter.
 */
public class FirebaseAuthFilter extends OncePerRequestFilter {

	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FirebaseAuthFilter.class);

	static final String BEARER_PREFIX = "Bearer ";

	/** Firebase ID tokens are ~1 KB; anything far larger is not one. */
	static final int MAX_TOKEN_LENGTH = 4096;

	private final IdTokenVerifier verifier;
	private final UserService userService;
	private final SecurityContextHolderStrategy contexts = SecurityContextHolder.getContextHolderStrategy();

	public FirebaseAuthFilter(IdTokenVerifier verifier, UserService userService) {
		this.verifier = verifier;
		this.userService = userService;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		List<String> headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
		if (headers.isEmpty()) {
			chain.doFilter(request, response);
			return;
		}
		String token = bearerToken(headers);
		if (token == null) {
			ApiError.write(response, ErrorCode.UNAUTHENTICATED);
			return;
		}
		if (token.length() > MAX_TOKEN_LENGTH) {
			ApiError.write(response, ErrorCode.TOKEN_INVALID);
			return;
		}

		VerifiedToken verified;
		try {
			verified = verifier.verify(token);
		}
		catch (TokenRejectedException e) {
			ApiError.write(response, e.code());
			return;
		}
		catch (AuthUnavailableException e) {
			ApiError.write(response, ErrorCode.AUTH_UNAVAILABLE);
			return;
		}

		User user;
		try {
			user = userService.syncFromToken(verified.uid(), verified.email());
		}
		catch (RuntimeException e) {
			// Database down or timed out. Exceptions thrown in a filter bypass ApiExceptionHandler, so answer here.
			// Class name only: the message can carry SQL, hostnames or the email.
			log.error("User sync failed: {}", e.getClass().getName());
			ApiError.write(response, ErrorCode.SERVICE_UNAVAILABLE);
			return;
		}
		AuthenticatedUser principal = new AuthenticatedUser(user.getId(), user.getFirebaseUid(), user.getEmail(),
				user.getRole());
		UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
		SecurityContext context = contexts.createEmptyContext();
		context.setAuthentication(authentication);
		contexts.setContext(context);
		try {
			chain.doFilter(request, response);
		}
		finally {
			contexts.clearContext();
		}
	}

	/** The token if there is exactly one header of the form {@code Bearer <token>} (no spaces), else null. */
	static String bearerToken(List<String> headers) {
		if (headers.size() != 1) {
			return null;
		}
		String header = headers.get(0);
		if (header == null || !header.startsWith(BEARER_PREFIX)) {
			return null;
		}
		String token = header.substring(BEARER_PREFIX.length());
		if (token.isBlank() || !token.equals(token.strip()) || token.contains(" ")) {
			return null;
		}
		return token;
	}

}
