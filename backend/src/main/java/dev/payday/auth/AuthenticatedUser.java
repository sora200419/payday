package dev.payday.auth;

import dev.payday.user.Role;

/** The principal for a request: built only from a verified token plus the users row, never from request data. */
public record AuthenticatedUser(long id, String firebaseUid, String email, Role role) {
}
