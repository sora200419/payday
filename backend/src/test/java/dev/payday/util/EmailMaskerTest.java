package dev.payday.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EmailMaskerTest {

	@Test
	void keepsFirstCharacterAndDomain() {
		assertThat(EmailMasker.mask("alice@example.com")).isEqualTo("a***@example.com");
		assertThat(EmailMasker.mask("a@x.io")).isEqualTo("a***@x.io");
	}

	@Test
	void handlesMissingOrOddValues() {
		assertThat(EmailMasker.mask(null)).isNull();
		assertThat(EmailMasker.mask("no-at-sign")).isEqualTo("***");
		assertThat(EmailMasker.mask("@example.com")).isEqualTo("***");
	}

}
