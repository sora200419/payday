import 'dart:async';

import 'package:payday/auth/auth_service.dart';

/// In-memory [AuthService]: no Firebase in tests.
class FakeAuthService implements AuthService {
  FakeAuthService({this.current});

  final _changes = StreamController<AuthUser?>.broadcast();
  AuthUser? current;

  /// Replaces the default "sign-in succeeds" behaviour.
  Future<void> Function(String email, String password)? onSignIn;

  final List<String> signInCalls = [];
  int signOutCalls = 0;

  /// Every idToken() call's forceRefresh value.
  final List<bool> tokenRequests = [];

  /// Called before a token is returned; throw from it to simulate a failed refresh.
  void Function(bool forceRefresh)? onIdToken;

  @override
  Stream<AuthUser?> authStateChanges() async* {
    yield current;
    yield* _changes.stream;
  }

  @override
  Future<void> signIn(String email, String password) async {
    signInCalls.add(email);
    if (onSignIn != null) {
      await onSignIn!(email, password);
      return;
    }
    current = AuthUser(uid: 'uid-$email', email: email);
    _changes.add(current);
  }

  @override
  Future<void> signOut() async {
    signOutCalls++;
    current = null;
    _changes.add(null);
  }

  @override
  Future<String?> idToken({bool forceRefresh = false}) async {
    tokenRequests.add(forceRefresh);
    onIdToken?.call(forceRefresh);
    if (current == null) return null;
    return forceRefresh ? 'token-refreshed' : 'token-1';
  }
}
