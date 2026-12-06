package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;

import dev.payday.earning.Earning;
import dev.payday.earning.EarningRepository;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Slice 2a step 1: the earnings happy path end to end (real port, security chain, MySQL container, fake verifier, fixed
 * clock). Validation, strict JSON, concurrency and IDOR cases come in later steps.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "payday.admin-uids=" + EarningApiTest.ADMIN_UID)
class EarningApiTest {

	static final String ADMIN_UID = "earnings-admin-1";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Value("${local.server.port}")
	int port;

	@Autowired
	EarningRepository earnings;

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

	private static JsonNode json(HttpResponse<String> response) {
		return JSON.readTree(response.body());
	}

	private static String creatorToken(String uid) {
		return "ok:" + uid + ":" + uid + "@example.com";
	}

	private static String adminToken() {
		return "ok:" + ADMIN_UID;
	}

	/** First sight of a token creates the users row; returns its id. */
	private long signIn(String token) throws Exception {
		HttpResponse<String> me = send("GET", "/api/me", null, token);
		assertThat(me.statusCode()).as(me.body()).isEqualTo(200);
		return json(me).path("id").asLong();
	}

	private static String newUid() {
		return "creator-" + UUID.randomUUID();
	}

	private static String newReference() {
		return "ref-" + UUID.randomUUID();
	}

	private static String body(long creatorId, String reference, String period, String amount, String note) {
		StringBuilder b = new StringBuilder("{\"creatorId\":").append(creatorId)
				.append(",\"reference\":\"").append(reference).append('"')
				.append(",\"period\":\"").append(period).append('"')
				.append(",\"amount\":\"").append(amount).append('"')
				.append(",\"currency\":\"USD\"");
		if (note != null) {
			b.append(",\"note\":\"").append(note).append('"');
		}
		return b.append('}').toString();
	}

	private HttpResponse<String> create(long creatorId, String reference, String period, String amount, String note)
			throws Exception {
		return send("POST", "/api/admin/earnings", body(creatorId, reference, period, amount, note), adminToken());
	}

	private long rowsFor(long creatorId) {
		return earnings.findAll().stream().filter(e -> e.getCreatorId() == creatorId).count();
	}

	@Test
	void adminCreatesAnEarningAndGetsTheRecordBack() throws Exception {
		long adminId = signIn(adminToken());
		long creator = signIn(creatorToken(newUid()));
		String reference = newReference();

		HttpResponse<String> response = create(creator, reference, "2026-01", "12.50", "January payout");

		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		JsonNode created = json(response);
		assertThat(created.path("id").asLong()).isPositive();
		assertThat(created.path("creatorId").asLong()).isEqualTo(creator);
		assertThat(created.path("createdBy").asLong()).isEqualTo(adminId);
		assertThat(created.path("reference").asString()).isEqualTo(reference);
		assertThat(created.path("period").asString()).isEqualTo("2026-01");
		assertThat(created.path("amount").isString()).as("amount is a JSON string").isTrue();
		assertThat(created.path("amount").asString()).isEqualTo("12.50");
		assertThat(created.path("currency").asString()).isEqualTo("USD");
		assertThat(created.path("status").asString()).isEqualTo("UNPAID");
		assertThat(created.path("note").asString()).isEqualTo("January payout");
		assertThat(created.path("createdAt").asString()).isEqualTo(TestAuthConfiguration.FIXED_NOW.toString());
	}

	@Test
	void timestampsSurviveTheDatabaseRoundTrip() throws Exception {
		signIn(adminToken());
		long creator = signIn(creatorToken(newUid()));
		long id = json(create(creator, newReference(), "2026-01", "5.00", null)).path("id").asLong();

		Earning stored = earnings.findById(id).orElseThrow();

		assertThat(stored.getCreatedAt()).isEqualTo(TestAuthConfiguration.FIXED_NOW);
		assertThat(stored.getUpdatedAt()).isEqualTo(TestAuthConfiguration.FIXED_NOW);
		assertThat(stored.getAmount()).isEqualByComparingTo("5.00");
	}

	@Test
	void sameRequestAgainIsAReplayThatReturnsTheOriginalRecord() throws Exception {
		signIn(adminToken());
		long creator = signIn(creatorToken(newUid()));
		String reference = newReference();

		HttpResponse<String> first = create(creator, reference, "2026-01", "12.50", "x");
		HttpResponse<String> replay = create(creator, reference, "2026-01", "12.50", "x");

		assertThat(first.statusCode()).isEqualTo(201);
		assertThat(replay.statusCode()).as(replay.body()).isEqualTo(200);
		assertThat(json(replay).path("id").asLong()).isEqualTo(json(first).path("id").asLong());
		assertThat(rowsFor(creator)).isEqualTo(1);
	}

	@Test
	void amountIsComparedAsANumberSo12Point5AndTwelvePoint50AreTheSameRequest() throws Exception {
		signIn(adminToken());
		long creator = signIn(creatorToken(newUid()));
		String reference = newReference();

		HttpResponse<String> first = create(creator, reference, "2026-01", "12.5", null);
		HttpResponse<String> replay = create(creator, reference, "2026-01", "12.50", null);

		assertThat(first.statusCode()).isEqualTo(201);
		assertThat(json(first).path("amount").asString()).isEqualTo("12.50");
		assertThat(replay.statusCode()).as(replay.body()).isEqualTo(200);
		assertThat(json(replay).path("id").asLong()).isEqualTo(json(first).path("id").asLong());
		assertThat(rowsFor(creator)).isEqualTo(1);
	}

	@Test
	void sameReferenceWithDifferentContentIsAConflictAndChangesNothing() throws Exception {
		signIn(adminToken());
		long creator = signIn(creatorToken(newUid()));
		String reference = newReference();
		HttpResponse<String> first = create(creator, reference, "2026-01", "12.50", "x");
		assertThat(first.statusCode()).isEqualTo(201);

		String[][] changes = { { "2026-01", "13.00", "x" }, { "2025-12", "12.50", "x" }, { "2026-01", "12.50", "y" },
				{ "2026-01", "12.50", null } };
		for (String[] change : changes) {
			HttpResponse<String> conflict = create(creator, reference, change[0], change[1], change[2]);
			assertThat(conflict.statusCode()).as(conflict.body()).isEqualTo(409);
			assertThat(json(conflict).path("error").path("code").asString()).isEqualTo("EARNING_CONFLICT");
		}

		Earning stored = earnings.findById(json(first).path("id").asLong()).orElseThrow();
		assertThat(stored.getAmount()).isEqualByComparingTo("12.50");
		assertThat(stored.getPeriod()).isEqualTo("2026-01");
		assertThat(stored.getNote()).isEqualTo("x");
		assertThat(rowsFor(creator)).isEqualTo(1);
	}

	@Test
	void sameReferenceForTwoCreatorsIsTwoEarnings() throws Exception {
		signIn(adminToken());
		long a = signIn(creatorToken(newUid()));
		long b = signIn(creatorToken(newUid()));
		String reference = newReference();

		HttpResponse<String> forA = create(a, reference, "2026-01", "1.00", null);
		HttpResponse<String> forB = create(b, reference, "2026-01", "1.00", null);

		assertThat(forA.statusCode()).isEqualTo(201);
		assertThat(forB.statusCode()).isEqualTo(201);
		assertThat(json(forA).path("id").asLong()).isNotEqualTo(json(forB).path("id").asLong());
	}

	@Test
	void unknownCreatorAndAdminTargetAreRejectedWith422() throws Exception {
		long adminId = signIn(adminToken());

		for (long target : new long[] { 999_999_999L, adminId }) {
			HttpResponse<String> response = create(target, newReference(), "2026-01", "1.00", null);
			assertThat(response.statusCode()).as(response.body()).isEqualTo(422);
			assertThat(json(response).path("error").path("code").asString()).isEqualTo("CREATOR_NOT_FOUND");
		}
		assertThat(rowsFor(adminId)).isZero();
	}

	@Test
	void creatorSeesOnlyOwnEarningsNewestPeriodFirstWithTotals() throws Exception {
		signIn(adminToken());
		String token = creatorToken(newUid());
		long me = signIn(token);
		long other = signIn(creatorToken(newUid()));
		long older = json(create(me, newReference(), "2025-11", "10.00", null)).path("id").asLong();
		long newestFirst = json(create(me, newReference(), "2026-01", "20.50", "bonus")).path("id").asLong();
		long newestSecond = json(create(me, newReference(), "2026-01", "0.25", null)).path("id").asLong();
		create(other, newReference(), "2026-01", "999.00", null);

		HttpResponse<String> response = send("GET", "/api/me/earnings", null, token);

		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		JsonNode body = json(response);
		JsonNode items = body.path("items");
		assertThat(items.size()).isEqualTo(3);
		assertThat(items.get(0).path("id").asLong()).isEqualTo(newestSecond);
		assertThat(items.get(1).path("id").asLong()).isEqualTo(newestFirst);
		assertThat(items.get(2).path("id").asLong()).isEqualTo(older);
		assertThat(items.get(1).path("amount").asString()).isEqualTo("20.50");
		assertThat(items.get(1).path("status").asString()).isEqualTo("UNPAID");
		assertThat(items.get(1).path("note").asString()).isEqualTo("bonus");
		assertThat(items.get(1).has("createdBy")).as("creator view hides createdBy").isFalse();
		assertThat(body.path("totals").path("unpaid").asString()).isEqualTo("30.75");
		assertThat(body.path("totals").path("paid").asString()).isEqualTo("0.00");
		assertThat(body.path("totals").path("currency").asString()).isEqualTo("USD");
	}

	@Test
	void creatorWithNoEarningsGetsAnEmptyListAndZeroTotalsAsStrings() throws Exception {
		String token = creatorToken(newUid());
		signIn(token);

		HttpResponse<String> response = send("GET", "/api/me/earnings", null, token);

		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		JsonNode body = json(response);
		assertThat(body.path("items").isArray()).isTrue();
		assertThat(body.path("items").size()).isZero();
		assertThat(body.path("totals").path("unpaid").isString()).isTrue();
		assertThat(body.path("totals").path("unpaid").asString()).isEqualTo("0.00");
		assertThat(body.path("totals").path("paid").asString()).isEqualTo("0.00");
		assertThat(body.path("totals").path("currency").asString()).isEqualTo("USD");
	}

	@Test
	void adminListsEarningsAndCanFilterByCreator() throws Exception {
		signIn(adminToken());
		long a = signIn(creatorToken(newUid()));
		long b = signIn(creatorToken(newUid()));
		String refA = newReference();
		create(a, refA, "2026-01", "1.00", null);
		create(b, newReference(), "2026-01", "2.00", null);

		JsonNode filtered = json(send("GET", "/api/admin/earnings?creatorId=" + a, null, adminToken())).path("items");
		JsonNode all = json(send("GET", "/api/admin/earnings", null, adminToken())).path("items");

		assertThat(filtered.size()).isEqualTo(1);
		assertThat(filtered.get(0).path("creatorId").asLong()).isEqualTo(a);
		assertThat(filtered.get(0).path("reference").asString()).isEqualTo(refA);
		assertThat(all.size()).isGreaterThanOrEqualTo(2);
	}

}
