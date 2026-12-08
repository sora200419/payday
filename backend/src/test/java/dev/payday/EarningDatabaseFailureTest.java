package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import dev.payday.earning.EarningRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The insert of a new earning fails inside the database: a lock conflict is retried once, anything else (and a second
 * lock conflict) is a 503 with the standard body. The repository is a spy over the real one, so the first lookup and the
 * retry hit MySQL. Same context configuration as {@link EarningServiceConcurrencyTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "payday.admin-uids=" + EarningServiceConcurrencyTest.ADMIN_UID)
class EarningDatabaseFailureTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** Exception messages can carry SQL and hostnames; none of it may reach the response or the log. */
	private static final String SECRET = "jdbc:mysql://secret-host:3306/payday";

	@Value("${local.server.port}")
	int port;

	@MockitoSpyBean
	EarningRepository earnings;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	private HttpResponse<String> send(String method, String path, String body, String token) throws Exception {
		return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
			.timeout(Duration.ofSeconds(10))
			.header("Authorization", "Bearer " + token)
			.header("Content-Type", "application/json")
			.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
			.build(), HttpResponse.BodyHandlers.ofString());
	}

	private long signIn(String token) throws Exception {
		HttpResponse<String> me = send("GET", "/api/me", null, token);
		assertThat(me.statusCode()).as(me.body()).isEqualTo(200);
		return JSON.readTree(me.body()).path("id").asLong();
	}

	private HttpResponse<String> create(long creatorId, String reference) throws Exception {
		String body = "{\"creatorId\":" + creatorId + ",\"reference\":\"" + reference
				+ "\",\"period\":\"2026-01\",\"amount\":\"12.50\",\"currency\":\"USD\"}";
		return send("POST", "/api/admin/earnings", body, "ok:" + EarningServiceConcurrencyTest.ADMIN_UID);
	}

	@SuppressWarnings("unchecked")
	private Answer<Object> realRepository() {
		return (Answer<Object>) Mockito.mockingDetails(earnings).getMockCreationSettings().getDefaultAnswer();
	}

	private long rowsWith(String reference) {
		return earnings.findAll().stream().filter(e -> e.getReference().equals(reference)).count();
	}

	private static void assertStandard503(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
		assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
		assertThat(response.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
		assertThat(response.body()).doesNotContain("secret-host").doesNotContain("jdbc").doesNotContain("Deadlock");
	}

	private static void assertLogHasClassNameOnly(CapturedOutput output, Class<?> failure) {
		assertThat(output.getAll()).contains(failure.getName());
		assertThat(output.getAll()).doesNotContain("secret-host").doesNotContain("Deadlock found");
		assertThat(output.getAll()).doesNotContain("Unhandled");
	}

	@Test
	void oneLockConflictOnInsertIsRetriedOnceAndTheEarningIsCreated(CapturedOutput output) throws Exception {
		signIn("ok:" + EarningServiceConcurrencyTest.ADMIN_UID);
		long creator = signIn("ok:creator-" + UUID.randomUUID());
		String reference = "lock-" + UUID.randomUUID();
		doThrow(new CannotAcquireLockException("Deadlock found when trying to get lock; " + SECRET))
			.doAnswer(realRepository())
			.when(earnings).saveAndFlush(any());

		HttpResponse<String> response = create(creator, reference);

		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		verify(earnings, times(2)).saveAndFlush(any());
		assertThat(rowsWith(reference)).isEqualTo(1);
		assertLogHasClassNameOnly(output, CannotAcquireLockException.class);
	}

	@Test
	void twoLockConflictsInARowAreA503AndNothingIsStored(CapturedOutput output) throws Exception {
		signIn("ok:" + EarningServiceConcurrencyTest.ADMIN_UID);
		long creator = signIn("ok:creator-" + UUID.randomUUID());
		String reference = "lock-" + UUID.randomUUID();
		doThrow(new CannotAcquireLockException("Deadlock found when trying to get lock; " + SECRET))
			.when(earnings).saveAndFlush(any());

		HttpResponse<String> response = create(creator, reference);

		assertStandard503(response);
		verify(earnings, times(2)).saveAndFlush(any());
		assertThat(rowsWith(reference)).isZero();
		assertLogHasClassNameOnly(output, CannotAcquireLockException.class);
	}

	@Test
	void databaseUnreachableOnInsertIsA503WithoutARetry(CapturedOutput output) throws Exception {
		signIn("ok:" + EarningServiceConcurrencyTest.ADMIN_UID);
		long creator = signIn("ok:creator-" + UUID.randomUUID());
		String reference = "down-" + UUID.randomUUID();
		doThrow(new DataAccessResourceFailureException("Communications link failure; " + SECRET))
			.when(earnings).saveAndFlush(any());

		HttpResponse<String> response = create(creator, reference);

		assertStandard503(response);
		verify(earnings, times(1)).saveAndFlush(any());
		assertThat(rowsWith(reference)).isZero();
		assertLogHasClassNameOnly(output, DataAccessResourceFailureException.class);
	}

	/**
	 * What a real outage throws: JpaTransactionManager cannot open the connection for the insert's transaction and wraps
	 * the cause in a CannotCreateTransactionException, which is not a DataAccessException.
	 */
	@Test
	void connectionThatCannotBeOpenedForTheInsertIsA503(CapturedOutput output) throws Exception {
		signIn("ok:" + EarningServiceConcurrencyTest.ADMIN_UID);
		long creator = signIn("ok:creator-" + UUID.randomUUID());
		String reference = "down-" + UUID.randomUUID();
		doThrow(new CannotCreateTransactionException("Could not open JPA EntityManager for transaction",
				new IllegalStateException(SECRET)))
			.when(earnings).saveAndFlush(any());

		HttpResponse<String> response = create(creator, reference);

		assertStandard503(response);
		verify(earnings, times(1)).saveAndFlush(any());
		assertThat(rowsWith(reference)).isZero();
		assertLogHasClassNameOnly(output, CannotCreateTransactionException.class);
	}

	/** Reads outside the create flow: the contract promises 503 for a database failure after sign-in, not 500. */
	@Test
	void creatorListIsA503WhenTheDatabaseFails(CapturedOutput output) throws Exception {
		String token = "ok:creator-" + UUID.randomUUID();
		signIn(token);
		doThrow(new DataAccessResourceFailureException("Communications link failure; " + SECRET))
			.when(earnings).findByCreatorId(anyLong(), any(Sort.class));

		assertStandard503(send("GET", "/api/me/earnings", null, token));
		assertLogHasClassNameOnly(output, DataAccessResourceFailureException.class);
	}

	@Test
	void adminListIsA503WhenNoConnectionCanBeOpened(CapturedOutput output) throws Exception {
		String admin = "ok:" + EarningServiceConcurrencyTest.ADMIN_UID;
		signIn(admin);
		CannotCreateTransactionException down = new CannotCreateTransactionException(
				"Could not open JPA EntityManager for transaction", new IllegalStateException(SECRET));
		doThrow(down).when(earnings).findAll(any(Sort.class));
		doThrow(down).when(earnings).findByCreatorId(anyLong(), any(Sort.class));

		assertStandard503(send("GET", "/api/admin/earnings", null, admin));
		assertStandard503(send("GET", "/api/admin/earnings?creatorId=1", null, admin));
		assertLogHasClassNameOnly(output, CannotCreateTransactionException.class);
	}

}
