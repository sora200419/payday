package dev.payday.auth;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Real Firebase wiring, active when {@code FIREBASE_PROJECT_ID} is set. Without it there is no {@link IdTokenVerifier}
 * bean and the app fails at startup (the security filter needs one), so production cannot run unverified.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("'${payday.firebase.project-id:}' != ''")
public class FirebaseConfig {

	static final String APP_NAME = "payday";

	/** Milliseconds; applies to the public-key fetch and the revocation lookup. */
	static final int CONNECT_TIMEOUT_MS = 5_000;
	static final int READ_TIMEOUT_MS = 5_000;

	@Bean(destroyMethod = "delete")
	FirebaseApp firebaseApp(@Value("${payday.firebase.project-id}") String projectId,
			@Value("${payday.firebase.service-account-json:}") String serviceAccountJson) {
		if (serviceAccountJson.isBlank()) {
			throw new IllegalStateException(
					"FIREBASE_PROJECT_ID is set but FIREBASE_SERVICE_ACCOUNT_JSON is empty; set both or neither.");
		}
		GoogleCredentials credentials;
		try {
			credentials = GoogleCredentials
					.fromStream(new ByteArrayInputStream(serviceAccountJson.getBytes(StandardCharsets.UTF_8)));
		}
		catch (IOException | RuntimeException e) {
			// Never include the cause: it can quote parts of the key.
			throw new IllegalStateException("FIREBASE_SERVICE_ACCOUNT_JSON could not be read as a service-account key ("
					+ e.getClass().getSimpleName() + ").");
		}
		FirebaseOptions options = FirebaseOptions.builder()
				.setCredentials(credentials)
				.setProjectId(projectId)
				.setConnectTimeout(CONNECT_TIMEOUT_MS)
				.setReadTimeout(READ_TIMEOUT_MS)
				.build();
		return FirebaseApp.initializeApp(options, APP_NAME);
	}

	@Bean
	IdTokenVerifier idTokenVerifier(FirebaseApp app) {
		return new FirebaseIdTokenVerifier(FirebaseAuth.getInstance(app));
	}

}
