import 'package:firebase_auth/firebase_auth.dart';

/// The signed-in Firebase account, as the app needs it.
class AuthUser {
  const AuthUser({required this.uid, this.email});

  final String uid;
  final String? email;
}

/// A sign-in that failed, with a message fit to show the user.
class AuthFailure implements Exception {
  const AuthFailure(this.message);

  final String message;

  @override
  String toString() => 'AuthFailure($message)';
}

/// The Firebase session can no longer produce a token (revoked, account disabled or deleted, password changed).
/// The only way forward is to sign in again.
class SessionEnded implements Exception {
  const SessionEnded();

  @override
  String toString() => 'SessionEnded';
}

/// What the screens need from Firebase Auth. Tests use a fake.
abstract class AuthService {
  /// Emits the current user (or null) now and on every sign-in / sign-out.
  Stream<AuthUser?> authStateChanges();

  /// Throws [AuthFailure] with a user-facing message.
  Future<void> signIn(String email, String password);

  Future<void> signOut();

  /// The Firebase ID token for the backend, or null when signed out.
  /// Throws [SessionEnded] when the session is dead, [AuthFailure] when the refresh could not reach Firebase.
  Future<String?> idToken({bool forceRefresh = false});
}

/// Maps Firebase Auth error codes to messages. With email enumeration
/// protection on, wrong email and wrong password both arrive as
/// `invalid-credential`, so the message does not say which one was wrong.
String messageForAuthCode(String code) {
  switch (code) {
    case 'invalid-credential':
    case 'wrong-password':
    case 'user-not-found':
    case 'invalid-email':
      return 'Email or password is incorrect.';
    case 'user-disabled':
      return 'This account is disabled.';
    case 'too-many-requests':
      return 'Too many attempts. Wait a moment and try again.';
    case 'network-request-failed':
      return 'No connection. Check your network and try again.';
    default:
      return 'Sign-in failed. Try again.';
  }
}

class FirebaseAuthService implements AuthService {
  FirebaseAuthService(this._auth);

  final FirebaseAuth _auth;

  static AuthUser? _toUser(User? user) =>
      user == null ? null : AuthUser(uid: user.uid, email: user.email);

  @override
  Stream<AuthUser?> authStateChanges() => _auth.authStateChanges().map(_toUser);

  @override
  Future<void> signIn(String email, String password) async {
    try {
      await _auth.signInWithEmailAndPassword(email: email, password: password);
    } on FirebaseAuthException catch (e) {
      throw AuthFailure(messageForAuthCode(e.code));
    }
  }

  @override
  Future<void> signOut() => _auth.signOut();

  @override
  Future<String?> idToken({bool forceRefresh = false}) async {
    final user = _auth.currentUser;
    if (user == null) return null;
    try {
      return await user.getIdToken(forceRefresh);
    } on FirebaseAuthException catch (e) {
      // Offline is not a reason to sign the user out; every other refresh failure is.
      if (e.code == 'network-request-failed') {
        throw AuthFailure(messageForAuthCode(e.code));
      }
      throw const SessionEnded();
    }
  }
}
