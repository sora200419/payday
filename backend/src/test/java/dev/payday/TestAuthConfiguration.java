package dev.payday;

import dev.payday.auth.AuthUnavailableException;
import dev.payday.auth.IdTokenVerifier;
import dev.payday.auth.TokenRejectedException;
import dev.payday.auth.VerifiedToken;
import dev.payday.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Test-only auth wiring: tests have no Firebase project, so {@code FirebaseConfig} is inactive and this fake is the only
 * {@link IdTokenVerifier}. The real SDK mapping is covered by {@code FirebaseIdTokenVerifierTest} and
 * {@code FirebaseForgedTokenTest}.
 *
 * <p>Fake tokens: {@code ok:<uid>} or {@code ok:<uid>:<email>} verify; {@code expired}, {@code revoked},
 * {@code disabled} map to their codes; {@code down} means Firebase is unreachable; anything else is forged.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestAuthConfiguration {

	public static final Instant FIXED_NOW = Instant.parse("2026-01-15T10:00:00Z");

	@Bean
	@Primary
	Clock fixedClock() {
		return Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
	}

	@Bean
	IdTokenVerifier fakeIdTokenVerifier() {
		return FakeIdTokenVerifier::verify;
	}

	public static final class FakeIdTokenVerifier {

		private FakeIdTokenVerifier() {
		}

		static VerifiedToken verify(String token) {
			if (token.startsWith("ok:")) {
				String[] parts = token.split(":", 3);
				return new VerifiedToken(parts[1], parts.length > 2 ? parts[2] : null);
			}
			switch (token) {
				case "expired" -> throw new TokenRejectedException(ErrorCode.TOKEN_EXPIRED);
				case "revoked" -> throw new TokenRejectedException(ErrorCode.TOKEN_REVOKED);
				case "disabled" -> throw new TokenRejectedException(ErrorCode.USER_DISABLED);
				case "down" -> throw new AuthUnavailableException();
				default -> throw new TokenRejectedException(ErrorCode.TOKEN_INVALID);
			}
		}

	}

}
