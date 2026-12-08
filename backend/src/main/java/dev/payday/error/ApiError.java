package dev.payday.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/** The one error shape: {@code { "error": { "code": "SNAKE_CASE", "message": "..." } }}. */
public record ApiError(Body error) {

	/** {@code field} names the offending request field for validation errors (never its value); omitted when null. */
	public record Body(String code, String message, @JsonInclude(JsonInclude.Include.NON_NULL) String field) {
	}

	public static ApiError of(ErrorCode code) {
		return of(code, null);
	}

	public static ApiError of(ErrorCode code, String field) {
		return new ApiError(new Body(code.name(), code.message(), field));
	}

	/**
	 * Writes the error from a servlet filter, before Spring MVC (and its JSON converter) is involved. Safe to build by
	 * hand because code and message are fixed enum text without quotes or backslashes.
	 */
	public static void write(HttpServletResponse response, ErrorCode code) throws IOException {
		response.setStatus(code.status().value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		if (code.status().value() == 401) {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
		}
		response.getWriter()
				.write("{\"error\":{\"code\":\"" + code.name() + "\",\"message\":\"" + code.message() + "\"}}");
		response.getWriter().flush();
	}

}
