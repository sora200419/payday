package dev.payday;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Spring Security's default in-memory user prints a random password to the log at startup, which would end up in
 * Railway's logs. The unique property forces a fresh context, so this class sees its own startup output.
 */
@ExtendWith(OutputCaptureExtension.class)
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "payday.test.context=startup-log")
class StartupLogTest {

	@Autowired
	UserDetailsService users;

	@Test
	void noGeneratedPasswordIsLogged(CapturedOutput output) {
		assertThat(output.getAll()).contains("Started StartupLogTest").doesNotContainIgnoringCase("generated security password");
	}

	@Test
	void thereAreNoPasswordUsers() {
		assertThatThrownBy(() -> users.loadUserByUsername("user")).isInstanceOf(UsernameNotFoundException.class);
	}

}
