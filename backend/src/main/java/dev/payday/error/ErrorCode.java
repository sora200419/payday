package dev.payday.error;

import org.springframework.http.HttpStatus;

/** Every error code the API returns. Messages are fixed text: never put request data, tokens or emails in them. */
public enum ErrorCode {

	UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Sign-in required."),
	TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "The sign-in token is not valid."),
	TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "The sign-in token has expired."),
	TOKEN_REVOKED(HttpStatus.UNAUTHORIZED, "The sign-in token has been revoked. Sign in again."),
	USER_DISABLED(HttpStatus.UNAUTHORIZED, "This account is disabled."),
	FORBIDDEN(HttpStatus.FORBIDDEN, "You do not have access to this resource."),
	BAD_REQUEST(HttpStatus.BAD_REQUEST, "The request could not be processed."),
	VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "One or more fields are invalid."),
	NOT_FOUND(HttpStatus.NOT_FOUND, "Not found."),
	EARNING_CONFLICT(HttpStatus.CONFLICT, "An earning with this reference already exists with different details."),
	CREATOR_NOT_FOUND(HttpStatus.UNPROCESSABLE_ENTITY, "No creator with this id."),
	METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed."),
	SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The service is temporarily unavailable. Try again shortly."),
	AUTH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Sign-in could not be checked right now. Try again shortly."),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong.");

	private final HttpStatus status;
	private final String message;

	ErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	public HttpStatus status() {
		return status;
	}

	public String message() {
		return message;
	}

}
