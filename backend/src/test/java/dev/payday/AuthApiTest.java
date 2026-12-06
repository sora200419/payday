package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;

import dev.payday.user.UserRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * The auth path end to end: real port, real security filter chain, MySQL container, fake token verifier (see
 * {@link TestAuthConfiguration} for the fake token format).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "payday.admin-uids=" + AuthApiTest.ADMIN_UID + ", other-admin")
class AuthApiTest {

	static final String ADMIN_UID = "admin-uid-1";

	@Value("${local.server.port}")
	int port;

	@Autowired
	UserRepository users;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	private HttpResponse<String> send(String method, String path, String body, String... headers) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.timeout(Duration.ofSeconds(10))
				.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
						: HttpRequest.BodyPublishers.ofString(body));
		for (int i = 0; i < headers.length; i += 2) {
			request.header(headers[i], headers[i + 1]);
		}
		return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> get(String path, String... headers) throws Exception {
		return send("GET", path, null, headers);
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	private static String newUid(String prefix) {
		return prefix + "-" + UUID.randomUUID();
	}

	private static void assertError(HttpResponse<String> response, int status, String code) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.body()).contains("\"error\"").contains("\"code\":\"" + code + "\"");
	}

	private static long idOf(HttpResponse<String> me) {
		Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(me.body());
		assertThat(m.find()).as(me.body()).isTrue();
		return Long.parseLong(m.group(1));
	}

	// --- no / malformed credentials ---

	@Test
	void noTokenIsUnauthenticated() throws Exception {
		HttpResponse<String> response = get("/api/me");
		assertError(response, 401, "UNAUTHENTICATED");
		assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
		assertError(get("/api/admin/users"), 401, "UNAUTHENTICATED");
	}

	@Test
	void malformedAuthorizationHeadersAreRejectedBeforeVerification() throws Exception {
		String valid = "ok:" + newUid("creator");
		for (String header : new String[] { "Basic dXNlcjpwYXNz", "Bearer ", "Bearer    ", "bearer " + valid,
				"BEARER " + valid, "Bearer  " + valid, "Bearer " + valid + " extra", "Token " + valid, valid }) {
			assertError(get("/api/me", "Authorization", header), 401, "UNAUTHENTICATED");
		}
	}

	@Test
	void twoAuthorizationHeadersAreRejected() throws Exception {
		HttpResponse<String> response = get("/api/me", "Authorization", bearer("ok:" + newUid("creator")),
				"Authorization", bearer("ok:" + ADMIN_UID));
		assertError(response, 401, "UNAUTHENTICATED");
	}

	@Test
	void oversizedTokenIsInvalid() throws Exception {
		assertError(get("/api/me", "Authorization", bearer("ok:" + "x".repeat(5000))), 401, "TOKEN_INVALID");
	}

	// --- verifier outcomes ---

	@Test
	void forgedTokenIsInvalidAndNeverEchoed() throws Exception {
		String forged = "forged-SECRET-eyJhbGciOiJSUzI1NiJ9.payload.sig";
		HttpResponse<String> response = get("/api/me", "Authorization", bearer(forged));
		assertError(response, 401, "TOKEN_INVALID");
		assertThat(response.body()).doesNotContain("SECRET").doesNotContain("eyJ");
	}

	@Test
	void expiredRevokedAndDisabledTokensMapToTheirCodes() throws Exception {
		assertError(get("/api/me", "Authorization", bearer("expired")), 401, "TOKEN_EXPIRED");
		assertError(get("/api/me", "Authorization", bearer("revoked")), 401, "TOKEN_REVOKED");
		assertError(get("/api/me", "Authorization", bearer("disabled")), 401, "USER_DISABLED");
	}

	@Test
	void verifierDownIs503NotAnonymous() throws Exception {
		assertError(get("/api/me", "Authorization", bearer("down")), 503, "AUTH_UNAVAILABLE");
	}

	@Test
	void rejectedTokensCreateNoUser() throws Exception {
		long before = users.count();
		get("/api/me", "Authorization", bearer("forged"));
		get("/api/me", "Authorization", bearer("expired"));
		get("/api/me", "Authorization", bearer("down"));
		assertThat(users.count()).isEqualTo(before);
	}

	// --- valid tokens ---

	@Test
	void validTokenReturnsCallerAndCreatesExactlyOneRow() throws Exception {
		String uid = newUid("creator");
		String token = bearer("ok:" + uid + ":Creator.One@example.com");

		HttpResponse<String> first = get("/api/me", "Authorization", token);
		HttpResponse<String> second = get("/api/me", "Authorization", token);

		assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
		assertThat(first.body()).contains("\"email\":\"Creator.One@example.com\"").contains("\"role\":\"CREATOR\"");
		assertThat(idOf(second)).isEqualTo(idOf(first));
		assertThat(users.findByFirebaseUid(uid)).isPresent();
		assertThat(users.findAll().stream().filter(u -> u.getFirebaseUid().equals(uid)).count()).isEqualTo(1);
	}

	@Test
	void allowlistedUidIsAdmin() throws Exception {
		HttpResponse<String> me = get("/api/me", "Authorization", bearer("ok:" + ADMIN_UID + ":boss@example.com"));
		assertThat(me.body()).contains("\"role\":\"ADMIN\"");
	}

	@Test
	void healthNeedsNoToken() throws Exception {
		assertThat(get("/actuator/health").statusCode()).isEqualTo(200);
	}

	@Test
	void unknownApiPathIsNotFoundForSignedInUser() throws Exception {
		assertError(get("/api/nope", "Authorization", bearer("ok:" + newUid("creator"))), 404, "NOT_FOUND");
	}

	@Test
	void springClientErrorsKeepTheirStatusAndTheStandardBody() throws Exception {
		HttpResponse<String> response = get("/api/me", "Authorization", bearer("ok:" + newUid("creator")), "Accept",
				"application/xml");
		assertError(response, 406, "BAD_REQUEST");
	}

	@Test
	void pathsOutsideApiAndActuatorAreDenied() throws Exception {
		assertThat(get("/").statusCode()).isEqualTo(401);
		assertThat(get("/", "Authorization", bearer("ok:" + newUid("creator"))).statusCode()).isEqualTo(403);
	}

	// --- admin endpoint ---

	@Test
	void adminListsUsersWithMaskedEmails() throws Exception {
		get("/api/me", "Authorization", bearer("ok:" + newUid("creator") + ":alice@example.com"));

		HttpResponse<String> response = get("/api/admin/users", "Authorization", bearer("ok:" + ADMIN_UID + ":boss@example.com"));

		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		assertThat(response.body()).contains("\"email\":\"a***@example.com\"")
			.contains("\"email\":\"b***@example.com\"")
			.doesNotContain("alice@example.com")
			.doesNotContain("boss@example.com")
			.contains("\"createdAt\":\"2026-01-15T10:00:00Z\"");
	}

	@Test
	void creatorIsForbiddenFromAdminEndpoint() throws Exception {
		assertError(get("/api/admin/users", "Authorization", bearer("ok:" + newUid("creator"))), 403, "FORBIDDEN");
	}

	@Test
	void pathVariantsNeverReachAdminEndpointForCreator() throws Exception {
		String creator = bearer("ok:" + newUid("creator"));
		for (String path : new String[] { "/API/admin/users", "/api/ADMIN/users", "/api/admin/users/",
				"/api/./admin/users", "/api/admin/../admin/users", "/api/x/../admin/users", "//api/admin/users",
				"/api%2Fadmin%2Fusers", "/api/admin%2Fusers", "/api/%61dmin/users", "/api;x=y/admin/users",
				"/api/admin/users;x=y", "/api/admin/users.json", "/api/admin/users?x=1" }) {
			HttpResponse<String> response = get(path, "Authorization", creator);
			assertThat(response.statusCode()).as(path + " -> " + response.body()).isNotEqualTo(200);
			assertThat(response.body()).as(path).doesNotContain("createdAt");
		}
	}

	// --- identity never from the request ---

	@Test
	void clientSuppliedIdentityIsIgnored() throws Exception {
		get("/api/me", "Authorization", bearer("ok:" + ADMIN_UID));
		String creator = bearer("ok:" + newUid("creator"));

		HttpResponse<String> me = get("/api/me?uid=" + ADMIN_UID + "&role=ADMIN&id=1", "Authorization", creator,
				"X-User-Id", "1", "X-Firebase-Uid", ADMIN_UID, "X-Role", "ADMIN");
		assertThat(me.statusCode()).isEqualTo(200);
		assertThat(me.body()).contains("\"role\":\"CREATOR\"");

		assertError(get("/api/admin/users?uid=" + ADMIN_UID, "Authorization", creator, "X-Firebase-Uid", ADMIN_UID,
				"X-Role", "ADMIN"), 403, "FORBIDDEN");

		HttpResponse<String> post = send("POST", "/api/me", "{\"role\":\"ADMIN\",\"firebaseUid\":\"" + ADMIN_UID + "\"}",
				"Authorization", creator, "Content-Type", "application/json");
		assertThat(post.statusCode()).isNotEqualTo(200);
		assertThat(get("/api/me", "Authorization", creator).body()).contains("\"role\":\"CREATOR\"");
	}

	@Test
	void anonymousCannotPostEither() throws Exception {
		HttpResponse<String> post = send("POST", "/api/admin/users", "{}", "Content-Type", "application/json");
		assertError(post, 401, "UNAUTHENTICATED");
	}

}
