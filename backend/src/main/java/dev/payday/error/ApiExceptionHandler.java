package dev.payday.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Maps errors raised inside controllers to the one error shape. Auth errors are written by the security layer. */
@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ApiError> business(ApiException e) {
		return respond(e.code());
	}

	@ExceptionHandler(NoResourceFoundException.class)
	ResponseEntity<ApiError> notFound() {
		return respond(ErrorCode.NOT_FOUND);
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	ResponseEntity<ApiError> methodNotAllowed() {
		return respond(ErrorCode.METHOD_NOT_ALLOWED);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> unexpected(Exception e) {
		// Spring's own 4xx exceptions (406, 415, missing parameter, unreadable body...) keep their status.
		if (e instanceof ErrorResponse rejected && rejected.getStatusCode().is4xxClientError()) {
			return ResponseEntity.status(rejected.getStatusCode())
				.contentType(MediaType.APPLICATION_JSON)
				.body(ApiError.of(ErrorCode.BAD_REQUEST));
		}
		// Class name only: exception messages can carry request data.
		log.error("Unhandled {}", e.getClass().getName());
		return respond(ErrorCode.INTERNAL_ERROR);
	}

	private static ResponseEntity<ApiError> respond(ErrorCode code) {
		// Explicit content type: the error body must not depend on the request's Accept header.
		return ResponseEntity.status(code.status()).contentType(MediaType.APPLICATION_JSON).body(ApiError.of(code));
	}

}
