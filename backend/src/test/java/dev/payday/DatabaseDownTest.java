package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import dev.payday.user.UserService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** The user table cannot be reached while a valid token arrives: the answer is still the one error shape, 503. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DatabaseDownTest {

	@Value("${local.server.port}")
	int port;

	@MockitoBean
	UserService userService;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	@Test
	void databaseFailureDuringSignInIsA503WithTheStandardBody() throws Exception {
		when(userService.syncFromToken(any(), any()))
			.thenThrow(new DataAccessResourceFailureException("could not connect to jdbc:mysql://secret-host:3306/payday"));

		HttpResponse<String> response = http.send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/me"))
					.timeout(Duration.ofSeconds(10))
					.header("Authorization", "Bearer ok:some-uid:a@example.com")
					.GET()
					.build(),
				HttpResponse.BodyHandlers.ofString());

		assertThat(response.statusCode()).isEqualTo(503);
		assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
		assertThat(response.body()).contains("\"error\"").contains("\"code\":\"SERVICE_UNAVAILABLE\"");
		assertThat(response.body()).doesNotContain("secret-host").doesNotContain("jdbc").doesNotContain("timestamp");
	}

}
