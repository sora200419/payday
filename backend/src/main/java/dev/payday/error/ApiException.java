package dev.payday.error;

/**
 * A business-rule failure that maps straight to one {@link ErrorCode}; carries no message so no data can leak. The
 * optional field name says which request field was rejected (never its value).
 */
public class ApiException extends RuntimeException {

	private final ErrorCode code;
	private final String field;

	public ApiException(ErrorCode code) {
		this(code, null);
	}

	public ApiException(ErrorCode code, String field) {
		super(code.name(), null, false, false);
		this.code = code;
		this.field = field;
	}

	public ErrorCode code() {
		return code;
	}

	public String field() {
		return field;
	}

}
