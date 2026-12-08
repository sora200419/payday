package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import dev.payday.earning.CreateEarningRequest;
import dev.payday.earning.EarningRepository;
import dev.payday.earning.EarningService;
import dev.payday.error.ApiException;
import dev.payday.error.ErrorCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two identical (or conflicting) creates start at the same moment, 20 rounds each, against the real MySQL container.
 * The repository is a spy that only counts duplicate-key failures, to show the race really reached the re-read path.
 * Same context configuration as {@link EarningDatabaseFailureTest}, so the two share one Spring context.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "payday.admin-uids=" + EarningServiceConcurrencyTest.ADMIN_UID)
class EarningServiceConcurrencyTest {

	static final String ADMIN_UID = "earnings-failure-admin";

	private static final int ROUNDS = 20;

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Value("${local.server.port}")
	int port;

	@Autowired
	EarningService service;

	@MockitoSpyBean
	EarningRepository earnings;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	private final ExecutorService pool = Executors.newFixedThreadPool(2);

	@AfterEach
	void stopPool() {
		pool.shutdownNow();
	}

	/** First sight of a token creates the users row; returns its id. */
	private long signIn(String token) throws Exception {
		HttpResponse<String> me = http.send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/me"))
					.timeout(Duration.ofSeconds(10))
					.header("Authorization", "Bearer " + token)
					.GET()
					.build(),
				HttpResponse.BodyHandlers.ofString());
		assertThat(me.statusCode()).as(me.body()).isEqualTo(200);
		return JSON.readTree(me.body()).path("id").asLong();
	}

	/** Counts inserts that failed on the unique key, passing every call through to the real repository. */
	private AtomicInteger countDuplicateKeyFailures() {
		@SuppressWarnings("unchecked")
		Answer<Object> real = (Answer<Object>) Mockito.mockingDetails(earnings).getMockCreationSettings()
			.getDefaultAnswer();
		AtomicInteger duplicates = new AtomicInteger();
		doAnswer(call -> {
			try {
				return real.answer(call);
			}
			catch (DataIntegrityViolationException e) {
				duplicates.incrementAndGet();
				throw e;
			}
		}).when(earnings).saveAndFlush(any());
		return duplicates;
	}

	/** Runs both calls on two threads released by one latch; each outcome is a Result or the Throwable it threw. */
	private List<Object> race(Callable<EarningService.Result> first, Callable<EarningService.Result> second)
			throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Object>> futures = new ArrayList<>();
		for (Callable<EarningService.Result> call : List.of(first, second)) {
			futures.add(pool.submit(() -> {
				start.await();
				try {
					return call.call();
				}
				catch (Throwable t) {
					return t;
				}
			}));
		}
		start.countDown();
		List<Object> outcomes = new ArrayList<>();
		for (Future<Object> future : futures) {
			try {
				outcomes.add(future.get(30, TimeUnit.SECONDS));
			}
			catch (ExecutionException e) {
				outcomes.add(e.getCause());
			}
		}
		return outcomes;
	}

	private long rowsWith(String reference) {
		return earnings.findAll().stream().filter(e -> e.getReference().equals(reference)).count();
	}

	@Test
	void twoIdenticalCreatesAtOnceMakeOneRowAndBothGetIt() throws Exception {
		long adminId = signIn("ok:" + ADMIN_UID);
		long creator = signIn("ok:creator-" + UUID.randomUUID());
		AtomicInteger duplicateKeys = countDuplicateKeyFailures();

		for (int round = 1; round <= ROUNDS; round++) {
			String reference = "race-" + UUID.randomUUID();
			CreateEarningRequest request = new CreateEarningRequest(creator, reference, "2026-01", "12.50", "USD", null);

			List<Object> outcomes = race(() -> service.create(adminId, request), () -> service.create(adminId, request));

			assertThat(outcomes).as("round %d", round).allMatch(EarningService.Result.class::isInstance);
			EarningService.Result a = (EarningService.Result) outcomes.get(0);
			EarningService.Result b = (EarningService.Result) outcomes.get(1);
			assertThat(a.created() ^ b.created()).as("round %d: one 201 and one 200", round).isTrue();
			assertThat(a.earning().getId()).as("round %d: same id", round).isEqualTo(b.earning().getId());
			assertThat(rowsWith(reference)).as("round %d: one row", round).isEqualTo(1);
		}
		assertThat(duplicateKeys.get()).as("rounds where the loser's insert hit the unique key").isPositive();
	}

	@Test
	void twoCreatesWithTheSameReferenceButDifferentAmountsMakeOneRowAndOneConflict() throws Exception {
		long adminId = signIn("ok:" + ADMIN_UID);
		long creator = signIn("ok:creator-" + UUID.randomUUID());
		AtomicInteger duplicateKeys = countDuplicateKeyFailures();

		for (int round = 1; round <= ROUNDS; round++) {
			String reference = "race-" + UUID.randomUUID();
			CreateEarningRequest small = new CreateEarningRequest(creator, reference, "2026-01", "1.00", "USD", null);
			CreateEarningRequest large = new CreateEarningRequest(creator, reference, "2026-01", "2.00", "USD", null);

			List<Object> outcomes = race(() -> service.create(adminId, small), () -> service.create(adminId, large));

			List<EarningService.Result> created = outcomes.stream()
				.filter(EarningService.Result.class::isInstance)
				.map(EarningService.Result.class::cast)
				.toList();
			List<Object> failed = outcomes.stream().filter(o -> !(o instanceof EarningService.Result)).toList();
			assertThat(created).as("round %d: one winner", round).hasSize(1);
			assertThat(created.get(0).created()).isTrue();
			assertThat(failed).as("round %d: one 409", round).singleElement()
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.EARNING_CONFLICT));
			assertThat(rowsWith(reference)).as("round %d: one row", round).isEqualTo(1);
			assertThat(earnings.findById(created.get(0).earning().getId()).orElseThrow().getAmount())
				.as("round %d: the stored amount is the winner's", round)
				.isEqualByComparingTo(created.get(0).earning().getAmount());
		}
		assertThat(duplicateKeys.get()).as("rounds where the loser's insert hit the unique key").isPositive();
	}

}
