import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:payday/api/api_client.dart';
import 'package:payday/app.dart';
import 'package:payday/auth/auth_service.dart';

import 'fakes.dart';

http.Response json(int status, Object body) =>
    http.Response(jsonEncode(body), status, headers: {'content-type': 'application/json'});

http.Response error(int status, String code) =>
    json(status, {'error': {'code': code, 'message': 'msg $code'}});

void main() {
  late FakeAuthService auth;
  late List<http.Request> requests;
  late List<http.Response> responses;

  ApiClient api() => ApiClient(
        auth: auth,
        baseUrl: 'https://api.test',
        client: MockClient((request) async {
          requests.add(request);
          return responses.isEmpty ? error(500, 'INTERNAL_ERROR') : responses.removeAt(0);
        }),
      );

  setUp(() {
    auth = FakeAuthService();
    requests = [];
    responses = [];
  });

  Future<void> start(WidgetTester tester) async {
    await tester.pumpWidget(PaydayApp(auth: auth, api: api()));
    await tester.pumpAndSettle();
  }

  Future<void> signIn(WidgetTester tester, {String email = 'c@example.com', String password = 'pw'}) async {
    await tester.enterText(find.byKey(const Key('email')), email);
    await tester.enterText(find.byKey(const Key('password')), password);
    await tester.tap(find.byKey(const Key('sign-in')));
  }

  group('sign in', () {
    testWidgets('empty fields show validation and do not call Firebase', (tester) async {
      await start(tester);

      await tester.tap(find.byKey(const Key('sign-in')));
      await tester.pump();

      expect(find.text('Enter your email.'), findsOneWidget);
      expect(find.text('Enter your password.'), findsOneWidget);
      expect(auth.signInCalls, isEmpty);
    });

    testWidgets('email without @ is rejected inline', (tester) async {
      await start(tester);

      await signIn(tester, email: 'not-an-email');
      await tester.pump();

      expect(find.text('Enter a valid email.'), findsOneWidget);
      expect(auth.signInCalls, isEmpty);
    });

    testWidgets('wrong password shows the inline message and stays on sign-in', (tester) async {
      auth.onSignIn = (_, __) async => throw const AuthFailure('Email or password is incorrect.');
      await start(tester);

      await signIn(tester);
      await tester.pumpAndSettle();

      expect(find.byKey(const Key('sign-in-error')), findsOneWidget);
      expect(find.text('Email or password is incorrect.'), findsOneWidget);
      expect(find.byKey(const Key('sign-in')), findsOneWidget);
    });

    testWidgets('button shows a spinner and is disabled while signing in', (tester) async {
      final pending = Completer<void>();
      auth.onSignIn = (_, __) => pending.future;
      await start(tester);

      await signIn(tester);
      await tester.pump();

      final button = tester.widget<FilledButton>(find.byKey(const Key('sign-in')));
      expect(button.onPressed, isNull);
      expect(find.descendant(of: find.byKey(const Key('sign-in')), matching: find.byType(CircularProgressIndicator)),
          findsOneWidget);

      await tester.tap(find.byKey(const Key('sign-in')), warnIfMissed: false);
      expect(auth.signInCalls, hasLength(1), reason: 'no double submit');

      pending.complete();
      await tester.pumpAndSettle();
      expect(tester.widget<FilledButton>(find.byKey(const Key('sign-in'))).onPressed, isNotNull);
    });
  });

  group('home', () {
    testWidgets('after sign-in shows email and role from /api/me, sent with the ID token', (tester) async {
      responses.add(json(200, {'id': 7, 'email': 'c@example.com', 'role': 'CREATOR'}));
      await start(tester);

      await signIn(tester);
      await tester.pumpAndSettle();

      expect(find.text('c@example.com'), findsOneWidget);
      expect(find.text('Creator'), findsOneWidget);
      expect(requests.single.url.toString(), 'https://api.test/api/me');
      expect(requests.single.headers['Authorization'], 'Bearer token-1');
    });

    testWidgets('admin role is shown as Admin', (tester) async {
      auth.current = const AuthUser(uid: 'a', email: 'boss@example.com');
      responses.add(json(200, {'id': 1, 'email': 'boss@example.com', 'role': 'ADMIN'}));
      await start(tester);

      expect(find.text('Admin'), findsOneWidget);
    });

    testWidgets('server error shows a message and Retry loads again', (tester) async {
      auth.current = const AuthUser(uid: 'c', email: 'c@example.com');
      responses
        ..add(error(503, 'AUTH_UNAVAILABLE'))
        ..add(json(200, {'id': 7, 'email': 'c@example.com', 'role': 'CREATOR'}));
      await start(tester);

      expect(find.byKey(const Key('me-error')), findsOneWidget);
      expect(find.text('msg AUTH_UNAVAILABLE'), findsOneWidget);

      await tester.tap(find.byKey(const Key('retry')));
      await tester.pumpAndSettle();

      expect(find.text('Creator'), findsOneWidget);
      expect(requests, hasLength(2));
    });

    testWidgets('a rejected token signs out and returns to sign-in', (tester) async {
      auth.current = const AuthUser(uid: 'c', email: 'c@example.com');
      responses.add(error(401, 'TOKEN_REVOKED'));
      await start(tester);

      expect(auth.signOutCalls, 1);
      expect(find.byKey(const Key('sign-in')), findsOneWidget);
    });

    testWidgets('expired token whose refresh fails (session revoked) returns to sign-in, no dead Retry', (tester) async {
      auth.current = const AuthUser(uid: 'c', email: 'c@example.com');
      auth.onIdToken = (forceRefresh) {
        if (forceRefresh) throw const SessionEnded();
      };
      responses.add(error(401, 'TOKEN_EXPIRED'));
      await start(tester);

      expect(auth.signOutCalls, 1);
      expect(find.byKey(const Key('sign-in')), findsOneWidget);
      expect(find.byKey(const Key('retry')), findsNothing);
    });

    testWidgets('expired token whose refresh cannot reach Firebase shows a retryable error and stays signed in',
        (tester) async {
      auth.current = const AuthUser(uid: 'c', email: 'c@example.com');
      auth.onIdToken = (forceRefresh) {
        if (forceRefresh) throw const AuthFailure('No connection. Check your network and try again.');
      };
      responses.add(error(401, 'TOKEN_EXPIRED'));
      await start(tester);

      expect(auth.signOutCalls, 0);
      expect(find.text('No connection. Check your network and try again.'), findsOneWidget);
      expect(find.byKey(const Key('retry')), findsOneWidget);
    });

    testWidgets('Sign out returns to the sign-in screen', (tester) async {
      auth.current = const AuthUser(uid: 'c', email: 'c@example.com');
      responses.add(json(200, {'id': 7, 'email': 'c@example.com', 'role': 'CREATOR'}));
      await start(tester);

      await tester.tap(find.byKey(const Key('sign-out')));
      await tester.pumpAndSettle();

      expect(find.byKey(const Key('sign-in')), findsOneWidget);
    });
  });
}
