package dev.payday.auth;

/** The token could not be checked (network, Firebase outage, unexpected SDK error). The request is refused with 503. */
public class AuthUnavailableException extends RuntimeException {

	public AuthUnavailableException() {
		super("AUTH_UNAVAILABLE", null, false, false);
	}

}
