package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;

import dev.payday.earning.AdminEarningController;
import dev.payday.user.MeController;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inbound request bodies are strict, and only inbound. (a) the MVC boundary rejects number-typed money and unknown
 * fields; (b) the global mapper stays lenient. (c), a Boot-configured RestClient staying lenient, is a required
 * test of slice 3, when the RestClient dependency arrives with the PayPal client (see docs/DECISIONS.md item 7).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "payday.admin-uids=" + JsonStrictnessScopeTest.ADMIN_UID)
class JsonStrictnessScopeTest {

	static final String ADMIN_UID = "strict-admin-1";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	record Known(int known) {
	}

	@Value("${local.server.port}")
	int port;

	@Autowired
	JsonMapper globalMapper;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	private HttpResponse<String> send(String method, String path, String body, String token) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.timeout(Duration.ofSeconds(10))
				.header("Authorization", "Bearer " + token)
				.header("Content-Type", "application/json")
				.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
						: HttpRequest.BodyPublishers.ofString(body));
		return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private long newCreatorId() throws Exception {
		HttpResponse<String> me = send("GET", "/api/me", null, "ok:creator-" + UUID.randomUUID());
		return JSON.readTree(me.body()).path("id").asLong();
	}

	private HttpResponse<String> postEarning(String bodyTemplate) throws Exception {
		send("GET", "/api/me", null, "ok:" + ADMIN_UID);
		String body = bodyTemplate.replace("CREATOR", Long.toString(newCreatorId()))
				.replace("REF", "ref-" + UUID.randomUUID());
		return send("POST", "/api/admin/earnings", body, "ok:" + ADMIN_UID);
	}

	private static void assertBadRequest(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
		assertThat(JSON.readTree(response.body()).path("error").path("code").asString()).isEqualTo("BAD_REQUEST");
	}

	@Test
	void jsonNumberAmountIsRejectedAtTheHttpBoundary() throws Exception {
		for (String amount : new String[] { "12.5", "12", "true", "1e3" }) {
			assertBadRequest(postEarning("{\"creatorId\":CREATOR,\"reference\":\"REF\",\"period\":\"2026-01\","
					+ "\"amount\":" + amount + ",\"currency\":\"USD\"}"));
		}
	}

	/**
	 * (b) The strictness is only on the MVC server converter. The application's own {@code JsonMapper} bean (what any
	 * other code, including a future client for an external API, gets by default) still ignores unknown fields.
	 */
	@Test
	void theGlobalJsonMapperBeanStaysLenient() {
		Known parsed = globalMapper.readValue("{\"known\":1,\"unknown\":2}", Known.class);

		assertThat(parsed.known()).isEqualTo(1);
	}

	/**
	 * The strict copy is also the converter MVC writes responses with, so its changes must be deserialization-only:
	 * every response body is byte-for-byte what the global (Boot-configured) mapper writes for the same value.
	 */
	@Test
	void responsesAreWrittenExactlyAsTheGlobalMapperWritesThem() throws Exception {
		HttpResponse<String> me = send("GET", "/api/me", null, "ok:" + ADMIN_UID + ":boss@example.com");
		assertThat(me.statusCode()).as(me.body()).isEqualTo(200);
		MeController.MeResponse meView = JSON.readValue(me.body(), MeController.MeResponse.class);
		assertThat(me.body()).isEqualTo(globalMapper.writeValueAsString(meView));

		HttpResponse<String> created = postEarning("{\"creatorId\":CREATOR,\"reference\":\"REF\",\"period\":\"2026-01\","
				+ "\"amount\":\"12.50\",\"currency\":\"USD\",\"note\":\"bonus\"}");
		assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
		AdminEarningController.AdminEarningView view = JSON.readValue(created.body(),
				AdminEarningController.AdminEarningView.class);
		assertThat(created.body()).isEqualTo(globalMapper.writeValueAsString(view));
	}

	@Test
	void unknownFieldInTheBodyIsRejected() throws Exception {
		assertBadRequest(postEarning("{\"creatorId\":CREATOR,\"reference\":\"REF\",\"period\":\"2026-01\","
				+ "\"amount\":\"12.50\",\"currency\":\"USD\",\"status\":\"PAID\"}"));
	}

}
