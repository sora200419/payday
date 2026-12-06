package dev.payday.util;

/** Masks emails in lists and logs: {@code alice@example.com} → {@code a***@example.com}. */
public final class EmailMasker {

	private EmailMasker() {
	}

	public static String mask(String email) {
		if (email == null) {
			return null;
		}
		int at = email.lastIndexOf('@');
		if (at <= 0) {
			return "***";
		}
		return email.charAt(0) + "***" + email.substring(at);
	}

}
