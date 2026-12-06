package dev.payday.error;

/** A business-rule failure that maps straight to one {@link ErrorCode}; carries no message so no data can leak. */
public class ApiException extends RuntimeException {

	private final ErrorCode code;

	public ApiException(ErrorCode code) {
		super(code.name(), null, false, false);
		this.code = code;
	}

	public ErrorCode code() {
		return code;
	}

}
