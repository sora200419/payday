import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:payday/api/api_client.dart';
import 'package:payday/auth/auth_service.dart';

import 'fakes.dart';

http.Response error(int status, String code) => http.Response(
    jsonEncode({'error': {'code': code, 'message': 'msg $code'}}), status,
    headers: {'content-type': 'application/json'});

final meOk = http.Response(jsonEncode({'id': 7, 'email': 'c@example.com', 'role': 'CREATOR'}), 200);

void main() {
  late FakeAuthService auth;
  late List<String> sentTokens;

  ApiClient client(List<http.Response> responses, {Duration timeout = const Duration(seconds: 10)}) =>
      ApiClient(
        auth: auth,
        baseUrl: 'https://api.test',
        timeout: timeout,
        client: MockClient((request) async {
          sentTokens.add(request.headers['Authorization']!);
          return responses.removeAt(0);
        }),
      );

  setUp(() {
    auth = FakeAuthService(current: const AuthUser(uid: 'c', email: 'c@example.com'));
    sentTokens = [];
  });

  test('expired token is refreshed once and the call retried', () async {
    final me = await client([error(401, 'TOKEN_EXPIRED'), meOk]).me();

    expect(me.role, 'CREATOR');
    expect(auth.tokenRequests, [false, true]);
    expect(sentTokens, ['Bearer token-1', 'Bearer token-refreshed']);
  });

  test('still expired after refresh: no third attempt, error surfaces', () async {
    final call = client([error(401, 'TOKEN_EXPIRED'), error(401, 'TOKEN_EXPIRED')]).me();

    await expectLater(call, throwsA(isA<ApiException>().having((e) => e.code, 'code', 'TOKEN_EXPIRED')));
    expect(sentTokens, hasLength(2));
  });

  test('refresh fails because the session ended: surfaces as 401 so the app signs out', () async {
    auth.onIdToken = (forceRefresh) {
      if (forceRefresh) throw const SessionEnded();
    };

    await expectLater(client([error(401, 'TOKEN_EXPIRED')]).me(),
        throwsA(isA<ApiException>().having((e) => e.isUnauthorized, 'isUnauthorized', isTrue)));
    expect(sentTokens, hasLength(1), reason: 'no retry without a token');
  });

  test('refresh fails because Firebase is unreachable: network error, not a sign-out', () async {
    auth.onIdToken = (forceRefresh) {
      if (forceRefresh) throw const AuthFailure('No connection. Check your network and try again.');
    };

    await expectLater(
        client([error(401, 'TOKEN_EXPIRED')]).me(),
        throwsA(isA<ApiException>()
            .having((e) => e.code, 'code', 'NETWORK')
            .having((e) => e.isUnauthorized, 'isUnauthorized', isFalse)));
  });

  test('other 401s are not retried', () async {
    final call = client([error(401, 'TOKEN_INVALID')]).me();

    await expectLater(
        call, throwsA(isA<ApiException>().having((e) => e.isUnauthorized, 'isUnauthorized', isTrue)));
    expect(auth.tokenRequests, [false]);
  });

  test('signed out: no request is sent', () async {
    auth.current = null;

    await expectLater(client([]).me(), throwsA(isA<ApiException>().having((e) => e.code, 'code', 'UNAUTHENTICATED')));
    expect(sentTokens, isEmpty);
  });

  test('slow server times out as a network error', () async {
    final api = ApiClient(
      auth: auth,
      baseUrl: 'https://api.test',
      timeout: const Duration(milliseconds: 20),
      client: MockClient((_) => Completer<http.Response>().future),
    );

    await expectLater(api.me(), throwsA(isA<ApiException>().having((e) => e.code, 'code', 'NETWORK')));
  });

  test('unreachable server is a network error', () async {
    final api = ApiClient(
      auth: auth,
      baseUrl: 'https://api.test',
      client: MockClient((_) async => throw http.ClientException('connection refused')),
    );

    await expectLater(api.me(), throwsA(isA<ApiException>().having((e) => e.status, 'status', isNull)));
  });

  test('non-JSON error body keeps the status', () async {
    await expectLater(client([http.Response('<html>Bad gateway</html>', 502)]).me(),
        throwsA(isA<ApiException>().having((e) => e.status, 'status', 502).having((e) => e.code, 'code', 'BAD_RESPONSE')));
  });

  test('200 with the wrong shape is a bad response, not a crash', () async {
    await expectLater(client([http.Response(jsonEncode({'id': 'x'}), 200)]).me(),
        throwsA(isA<ApiException>().having((e) => e.code, 'code', 'BAD_RESPONSE')));
  });

  test('Firebase error codes map to messages that do not reveal which field was wrong', () {
    expect(messageForAuthCode('invalid-credential'), 'Email or password is incorrect.');
    expect(messageForAuthCode('wrong-password'), messageForAuthCode('user-not-found'));
    expect(messageForAuthCode('user-disabled'), 'This account is disabled.');
    expect(messageForAuthCode('too-many-requests'), contains('Too many attempts'));
    expect(messageForAuthCode('something-new'), 'Sign-in failed. Try again.');
  });
}
