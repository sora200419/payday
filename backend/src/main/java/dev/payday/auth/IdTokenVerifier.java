package dev.payday.auth;

/** Checks a Firebase ID token. The only production implementation is {@link FirebaseIdTokenVerifier}. */
public interface IdTokenVerifier {

	/**
	 * @return the verified identity
	 * @throws TokenRejectedException the token is not acceptable (401)
	 * @throws AuthUnavailableException the token could not be checked, e.g. Firebase unreachable (503)
	 */
	VerifiedToken verify(String idToken);

}
