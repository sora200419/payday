package dev.payday.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Maps errors raised inside controllers to the one error shape. Auth errors are written by the security layer. */
@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ApiError> business(ApiException e) {
		return respond(e.code(), e.field());
	}

	/** Bean Validation failed: report the (alphabetically first) field name, never the value. */
	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ApiError> invalidFields(MethodArgumentNotValidException e) {
		String field = e.getBindingResult().getFieldErrors().stream()
				.map(FieldError::getField)
				.sorted()
				.findFirst()
				.orElse(null);
		return respond(ErrorCode.VALIDATION_FAILED, field);
	}

	/** Unreadable body: bad JSON, number where a string is required, unknown or duplicate field. Fixed message. */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiError> unreadableBody() {
		return respond(ErrorCode.BAD_REQUEST);
	}

	/** {@code ?creatorId=abc}: not an {@link ErrorResponse}, so without this it would fall through to the 500. */
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<ApiError> badParameterType() {
		return respond(ErrorCode.BAD_REQUEST);
	}

	/**
	 * The database is unreachable or busy during a read (the create flow maps its own failures in EarningService). Only
	 * "unavailable" kinds: an integrity error is a bug and still falls through to 500. Class name only in the log.
	 */
	@ExceptionHandler({ TransientDataAccessException.class, DataAccessResourceFailureException.class,
			RecoverableDataAccessException.class, CannotCreateTransactionException.class })
	ResponseEntity<ApiError> databaseUnavailable(Exception e) {
		log.error("Database unavailable: {}", e.getClass().getName());
		return respond(ErrorCode.SERVICE_UNAVAILABLE);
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
		return respond(code, null);
	}

	private static ResponseEntity<ApiError> respond(ErrorCode code, String field) {
		// Explicit content type: the error body must not depend on the request's Accept header.
		return ResponseEntity.status(code.status())
			.contentType(MediaType.APPLICATION_JSON)
			.body(ApiError.of(code, field));
	}

}
