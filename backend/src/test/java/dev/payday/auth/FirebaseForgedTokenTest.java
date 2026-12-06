package dev.payday.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import dev.payday.error.ErrorCode;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The real Admin SDK 9.12.0 against a token we signed ourselves, with the claims a real Firebase token would have. The
 * SDK checks the claims first, then fetches Google's public keys and fails the signature. This needs network access to
 * Google (CI has it); offline, the key fetch fails, our verifier answers AUTH_UNAVAILABLE and this test fails loudly
 * instead of passing.
 *
 * <p>iat/exp are relative to the real clock because the SDK checks them against the real clock; the token is always
 * fresh, so the test does not start failing with the date.
 */
class FirebaseForgedTokenTest {

	private static final String PROJECT_ID = "payday-forged-token-test";

	private static FirebaseApp app;

	@BeforeAll
	static void startSdk() {
		// Dummy credentials: the forged token must fail before any authenticated call (revocation lookup) is made.
		GoogleCredentials credentials = GoogleCredentials
			.create(new AccessToken("test-only-dummy-access-token", Date.from(Instant.now().plusSeconds(3600))));
		FirebaseOptions options = FirebaseOptions.builder()
			.setCredentials(credentials)
			.setProjectId(PROJECT_ID)
			.setConnectTimeout(5_000)
			.setReadTimeout(5_000)
			.build();
		app = FirebaseApp.initializeApp(options, "forged-token-test-" + UUID.randomUUID());
	}

	@AfterAll
	static void stopSdk() {
		app.delete();
	}

	private static String selfSignedToken(String kid) throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		KeyPair keys = generator.generateKeyPair();
		Instant now = Instant.now();
		JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer("https://securetoken.google.com/" + PROJECT_ID)
			.audience(PROJECT_ID)
			.subject("attacker-uid")
			.issueTime(Date.from(now.minusSeconds(60)))
			.expirationTime(Date.from(now.plusSeconds(3600)))
			.claim("auth_time", now.minusSeconds(60).getEpochSecond())
			.claim("email", "attacker@example.com")
			.build();
		SignedJWT jwt = new SignedJWT(
				new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(kid).type(JOSEObjectType.JWT).build(), claims);
		jwt.sign(new RSASSASigner(keys.getPrivate()));
		return jwt.serialize();
	}

	@Test
	void selfSignedTokenWithUnknownKidIsInvalid() throws Exception {
		FirebaseIdTokenVerifier verifier = new FirebaseIdTokenVerifier(FirebaseAuth.getInstance(app));
		String forged = selfSignedToken("forged-kid-" + UUID.randomUUID());

		assertThatThrownBy(() -> verifier.verify(forged)).isInstanceOfSatisfying(TokenRejectedException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.TOKEN_INVALID));
	}

	@Test
	void garbageIsInvalid() {
		FirebaseIdTokenVerifier verifier = new FirebaseIdTokenVerifier(FirebaseAuth.getInstance(app));

		assertThatThrownBy(() -> verifier.verify("garbage")).isInstanceOfSatisfying(TokenRejectedException.class,
				e -> assertThat(e.code()).isEqualTo(ErrorCode.TOKEN_INVALID));
	}

}
