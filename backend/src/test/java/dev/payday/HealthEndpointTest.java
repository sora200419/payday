package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Walking-skeleton check: the real app on a real port, backed by a MySQL container. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HealthEndpointTest {

	@Value("${local.server.port}")
	int port;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	private HttpResponse<String> get(String path) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.timeout(Duration.ofSeconds(10))
				.GET()
				.build();
		return http.send(request, HttpResponse.BodyHandlers.ofString());
	}

	@Test
	void healthIsUpWithoutDetails() throws Exception {
		HttpResponse<String> response = get("/actuator/health");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).contains("\"status\":\"UP\"");
		// show-details=never: no component breakdown (db host, versions) is leaked
		assertThat(response.body()).doesNotContain("\"components\"").doesNotContain("\"details\"");
	}

	@Test
	void otherActuatorEndpointsAreNotExposed() throws Exception {
		for (String path : new String[] { "/actuator/env", "/actuator/beans", "/actuator/info", "/actuator/metrics" }) {
			assertThat(get(path).statusCode()).as(path).isEqualTo(404);
		}
	}

}
