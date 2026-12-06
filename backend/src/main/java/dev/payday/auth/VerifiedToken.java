package dev.payday.auth;

/** Identity taken from a verified ID token. {@code email} may be null. */
public record VerifiedToken(String uid, String email) {
}
