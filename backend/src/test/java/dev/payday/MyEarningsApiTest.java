package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * IDOR on {@code GET /api/me/earnings}: the creator is taken from the verified token only. Query parameters and
 * {@code X-*} headers naming another user change nothing. Same context configuration as {@link EarningApiTest}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "payday.admin-uids=" + EarningApiTest.ADMIN_UID)
class MyEarningsApiTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Value("${local.server.port}")
	int port;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	private HttpResponse<String> send(String method, String path, String body, String token, String... headers)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
			.timeout(Duration.ofSeconds(10))
			.header("Authorization", "Bearer " + token)
			.header("Content-Type", "application/json")
			.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		for (int i = 0; i < headers.length; i += 2) {
			request.header(headers[i], headers[i + 1]);
		}
		return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private long signIn(String token) throws Exception {
		HttpResponse<String> me = send("GET", "/api/me", null, token);
		assertThat(me.statusCode()).as(me.body()).isEqualTo(200);
		return JSON.readTree(me.body()).path("id").asLong();
	}

	private long create(long creatorId, String amount) throws Exception {
		String body = "{\"creatorId\":" + creatorId + ",\"reference\":\"idor-" + UUID.randomUUID()
				+ "\",\"period\":\"2026-01\",\"amount\":\"" + amount + "\",\"currency\":\"USD\"}";
		HttpResponse<String> response = send("POST", "/api/admin/earnings", body, "ok:" + EarningApiTest.ADMIN_UID);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		return JSON.readTree(response.body()).path("id").asLong();
	}

	private static List<Long> ids(JsonNode body) {
		List<Long> ids = new ArrayList<>();
		body.path("items").forEach(item -> ids.add(item.path("id").asLong()));
		return ids;
	}

	/** Every way of naming the other creator that a client could try. */
	private List<HttpResponse<String>> spoofedRequests(String token, long otherId, String otherUid) throws Exception {
		return List.of(
				send("GET", "/api/me/earnings", null, token),
				send("GET", "/api/me/earnings?creatorId=" + otherId, null, token),
				send("GET", "/api/me/earnings?creatorId=" + otherId + "&id=" + otherId + "&uid=" + otherUid, null, token),
				send("GET", "/api/me/earnings", null, token, "X-User-Id", String.valueOf(otherId), "X-Firebase-Uid",
						otherUid, "X-Creator-Id", String.valueOf(otherId)));
	}

	@Test
	void aCreatorSeesOnlyOwnEarningsAndTotalsWhateverTheRequestSaysAboutOthers() throws Exception {
		signIn("ok:" + EarningApiTest.ADMIN_UID);
		String uidA = "creator-a-" + UUID.randomUUID();
		String uidB = "creator-b-" + UUID.randomUUID();
		long a = signIn("ok:" + uidA);
		long b = signIn("ok:" + uidB);
		long own = create(a, "1.25");
		create(b, "500.00");
		create(b, "70.00");

		for (HttpResponse<String> response : spoofedRequests("ok:" + uidA, b, uidB)) {
			assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
			JsonNode body = JSON.readTree(response.body());
			assertThat(ids(body)).as(response.request().uri().toString()).containsExactly(own);
			assertThat(body.path("totals").path("unpaid").asString()).isEqualTo("1.25");
			assertThat(body.path("totals").path("paid").asString()).isEqualTo("0.00");
			assertThat(response.body()).doesNotContain("500.00").doesNotContain("70.00");
		}
	}

	@Test
	void aCreatorWithNoEarningsStillSeesNothingWhenNamingSomeoneWhoHasThem() throws Exception {
		signIn("ok:" + EarningApiTest.ADMIN_UID);
		String uidEmpty = "creator-empty-" + UUID.randomUUID();
		String uidRich = "creator-rich-" + UUID.randomUUID();
		signIn("ok:" + uidEmpty);
		long rich = signIn("ok:" + uidRich);
		create(rich, "999.00");

		for (HttpResponse<String> response : spoofedRequests("ok:" + uidEmpty, rich, uidRich)) {
			assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
			JsonNode body = JSON.readTree(response.body());
			assertThat(body.path("items").isArray()).isTrue();
			assertThat(body.path("items").size()).as(response.request().uri().toString()).isZero();
			assertThat(body.path("totals").path("unpaid").asString()).isEqualTo("0.00");
			assertThat(body.path("totals").path("paid").asString()).isEqualTo("0.00");
			assertThat(body.path("totals").path("currency").asString()).isEqualTo("USD");
		}
	}

}
