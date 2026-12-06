package dev.payday.auth;

import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import dev.payday.error.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies ID tokens with the Firebase Admin SDK: signature (Google public keys), {@code aud}, {@code iss},
 * {@code exp}, {@code iat}, {@code sub}, and with {@code checkRevoked=true} also revocation and disabled accounts.
 *
 * <p>Logs only error codes. Never the token, and never the SDK exception message or cause, which can quote it.
 */
public class FirebaseIdTokenVerifier implements IdTokenVerifier {

	private static final Logger log = LoggerFactory.getLogger(FirebaseIdTokenVerifier.class);

	/**
	 * The one SDK call, as a seam: the SDK's {@code FirebaseAuth} and {@code FirebaseToken} are final classes with
	 * non-public constructors, so unit tests substitute this instead of mocking them.
	 */
	@FunctionalInterface
	interface SdkCheck {

		VerifiedToken verify(String idToken, boolean checkRevoked) throws FirebaseAuthException;

	}

	private final SdkCheck sdk;

	public FirebaseIdTokenVerifier(FirebaseAuth auth) {
		this((idToken, checkRevoked) -> {
			FirebaseToken token = auth.verifyIdToken(idToken, checkRevoked);
			return new VerifiedToken(token.getUid(), token.getEmail());
		});
	}

	FirebaseIdTokenVerifier(SdkCheck sdk) {
		this.sdk = sdk;
	}

	@Override
	public VerifiedToken verify(String idToken) {
		try {
			// checkRevoked=true: also rejects revoked tokens and disabled accounts (one extra lookup per request).
			return sdk.verify(idToken, true);
		}
		catch (FirebaseAuthException e) {
			ErrorCode code = map(e.getAuthErrorCode());
			if (code == ErrorCode.AUTH_UNAVAILABLE) {
				log.warn("Firebase token check unavailable: authErrorCode={} errorCode={}", e.getAuthErrorCode(),
						e.getErrorCode());
				throw new AuthUnavailableException();
			}
			log.info("Firebase token rejected: authErrorCode={}", e.getAuthErrorCode());
			throw new TokenRejectedException(code);
		}
		catch (IllegalArgumentException e) {
			// The SDK's precondition for a null or empty token.
			throw new TokenRejectedException(ErrorCode.TOKEN_INVALID);
		}
		catch (RuntimeException e) {
			log.warn("Firebase token check failed unexpectedly: {}", e.getClass().getName());
			throw new AuthUnavailableException();
		}
	}

	/** Token problems are 401; anything else (key fetch failure, revocation lookup failure, unknown) is 503. */
	static ErrorCode map(AuthErrorCode authErrorCode) {
		if (authErrorCode == null) {
			return ErrorCode.AUTH_UNAVAILABLE;
		}
		return switch (authErrorCode) {
			case EXPIRED_ID_TOKEN -> ErrorCode.TOKEN_EXPIRED;
			case REVOKED_ID_TOKEN -> ErrorCode.TOKEN_REVOKED;
			case USER_DISABLED -> ErrorCode.USER_DISABLED;
			case INVALID_ID_TOKEN, USER_NOT_FOUND, TENANT_ID_MISMATCH -> ErrorCode.TOKEN_INVALID;
			default -> ErrorCode.AUTH_UNAVAILABLE;
		};
	}

}
