package dev.payday.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.firebase.ErrorCode;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuthException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;

/**
 * Mapping of Admin SDK outcomes. The SDK call is replaced through the {@code SdkCheck} seam (the SDK classes are
 * final); the real SDK is exercised by {@link FirebaseForgedTokenTest}.
 */
class FirebaseIdTokenVerifierTest {

	/** Looks like a JWT and is unique, so any leak into logs or messages is easy to spot. */
	private static final String TOKEN = "eyJhbGciOiJSUzI1NiJ9.LEAKCHECK-payload.LEAKCHECK-signature";

	/** Every checkRevoked value the verifier passed to the SDK. */
	private final List<Boolean> checkRevokedArgs = new ArrayList<>();

	private final Logger logger = (Logger) LoggerFactory.getLogger(FirebaseIdTokenVerifier.class);
	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	@BeforeEach
	void captureLogs() {
		logs.start();
		logger.addAppender(logs);
	}

	@AfterEach
	void assertTokenNeverLoggedAndAlwaysCheckedForRevocation() {
		logger.detachAppender(logs);
		for (ILoggingEvent event : logs.list) {
			assertThat(event.getFormattedMessage()).doesNotContain("LEAKCHECK");
			assertThat(event.getThrowableProxy()).as("no exception (and its message) is logged").isNull();
		}
		assertThat(checkRevokedArgs).isNotEmpty().containsOnly(true);
	}

	private FirebaseIdTokenVerifier returning(VerifiedToken result) {
		return new FirebaseIdTokenVerifier((idToken, checkRevoked) -> {
			checkRevokedArgs.add(checkRevoked);
			return result;
		});
	}

	private FirebaseIdTokenVerifier throwing(Exception error) {
		return new FirebaseIdTokenVerifier((idToken, checkRevoked) -> {
			checkRevokedArgs.add(checkRevoked);
			if (error instanceof FirebaseAuthException e) {
				throw e;
			}
			throw (RuntimeException) error;
		});
	}

	/** The SDK's own messages quote token details; build the exception the way the SDK does. */
	private static FirebaseAuthException sdkError(ErrorCode errorCode, AuthErrorCode authErrorCode, Throwable cause) {
		return new FirebaseAuthException(errorCode, "Firebase ID token rejected: " + TOKEN, cause, null, authErrorCode);
	}

	@Test
	void validTokenIsCheckedWithRevocationAndReturnsIdentity() {
		VerifiedToken identity = new VerifiedToken("uid-1", "a@example.com");

		assertThat(returning(identity).verify(TOKEN)).isEqualTo(identity);
	}

	@ParameterizedTest
	@CsvSource({ "EXPIRED_ID_TOKEN, TOKEN_EXPIRED", "REVOKED_ID_TOKEN, TOKEN_REVOKED", "USER_DISABLED, USER_DISABLED",
			"INVALID_ID_TOKEN, TOKEN_INVALID", "USER_NOT_FOUND, TOKEN_INVALID", "TENANT_ID_MISMATCH, TOKEN_INVALID" })
	void tokenProblemsAreRejectedWithTheirCode(AuthErrorCode sdkCode, dev.payday.error.ErrorCode expected) {
		FirebaseIdTokenVerifier verifier = throwing(sdkError(ErrorCode.INVALID_ARGUMENT, sdkCode, null));

		assertThatThrownBy(() -> verifier.verify(TOKEN)).isInstanceOfSatisfying(TokenRejectedException.class, e -> {
			assertThat(e.code()).isEqualTo(expected);
			assertThat(e.getMessage()).doesNotContain("LEAKCHECK");
			assertThat(e.getCause()).isNull();
		});
	}

	@Test
	void publicKeyFetchFailureIsUnavailableNot401() {
		FirebaseIdTokenVerifier verifier = throwing(
				sdkError(ErrorCode.UNKNOWN, AuthErrorCode.CERTIFICATE_FETCH_FAILED, new IOException("connect timed out")));

		assertThatThrownBy(() -> verifier.verify(TOKEN)).isInstanceOf(AuthUnavailableException.class).hasNoCause();
	}

	@Test
	void revocationLookupNetworkFailureIsUnavailable() {
		// getUser() during checkRevoked failed at the HTTP layer: no AuthErrorCode.
		FirebaseIdTokenVerifier verifier = throwing(sdkError(ErrorCode.UNAVAILABLE, null, new IOException("reset")));

		assertThatThrownBy(() -> verifier.verify(TOKEN)).isInstanceOf(AuthUnavailableException.class);
	}

	@Test
	void unexpectedRuntimeErrorIsUnavailable() {
		FirebaseIdTokenVerifier verifier = throwing(new IllegalStateException("boom " + TOKEN));

		assertThatThrownBy(() -> verifier.verify(TOKEN)).isInstanceOf(AuthUnavailableException.class).hasNoCause();
	}

	@Test
	void sdkPreconditionFailureIsInvalidToken() {
		FirebaseIdTokenVerifier verifier = throwing(new IllegalArgumentException("empty"));

		assertThatThrownBy(() -> verifier.verify(TOKEN)).isInstanceOfSatisfying(TokenRejectedException.class,
				e -> assertThat(e.code()).isEqualTo(dev.payday.error.ErrorCode.TOKEN_INVALID));
	}

	@Test
	void everyAuthErrorCodeMapsToAFailure() {
		checkRevokedArgs.add(true); // no SDK call in this test
		for (AuthErrorCode code : AuthErrorCode.values()) {
			assertThat(FirebaseIdTokenVerifier.map(code)).as(code.name())
				.isIn(dev.payday.error.ErrorCode.TOKEN_EXPIRED, dev.payday.error.ErrorCode.TOKEN_REVOKED,
						dev.payday.error.ErrorCode.USER_DISABLED, dev.payday.error.ErrorCode.TOKEN_INVALID,
						dev.payday.error.ErrorCode.AUTH_UNAVAILABLE);
		}
	}

}
