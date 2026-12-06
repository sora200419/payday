package dev.payday.auth;

import dev.payday.error.ErrorCode;

/** The token was checked and is not acceptable. Carries no token text. */
public class TokenRejectedException extends RuntimeException {

	private final ErrorCode code;

	public TokenRejectedException(ErrorCode code) {
		super(code.name(), null, false, false);
		this.code = code;
	}

	public ErrorCode code() {
		return code;
	}

}
