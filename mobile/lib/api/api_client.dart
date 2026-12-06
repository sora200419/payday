import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;

import '../auth/auth_service.dart';

/// Backend base URL: `--dart-define=API_BASE_URL=...` (Android emulator to a
/// local backend: `http://10.0.2.2:8080`); defaults to the Railway demo.
const String apiBaseUrl = String.fromEnvironment(
  'API_BASE_URL',
  defaultValue: 'https://payday-production-5987b67e.up.railway.app',
);

/// A failed API call. [status] is null when the server was not reached.
class ApiException implements Exception {
  const ApiException(this.status, this.code, this.message);

  final int? status;

  /// The backend's error code (e.g. `TOKEN_INVALID`), or `NETWORK` / `BAD_RESPONSE`.
  final String code;
  final String message;

  bool get isUnauthorized => status == 401;

  @override
  String toString() => 'ApiException($status, $code)';
}

/// `GET /api/me`.
class Me {
  const Me({required this.id, required this.email, required this.role});

  factory Me.fromJson(Map<String, dynamic> json) => Me(
        id: json['id'] as int,
        email: json['email'] as String?,
        role: json['role'] as String,
      );

  final int id;
  final String? email;
  final String role;
}

class ApiClient {
  ApiClient({
    required AuthService auth,
    http.Client? client,
    this.baseUrl = apiBaseUrl,
    this.timeout = const Duration(seconds: 10),
  })  : _auth = auth,
        _client = client ?? http.Client();

  final AuthService _auth;
  final http.Client _client;
  final String baseUrl;
  final Duration timeout;

  Future<Me> me() async {
    final json = await _getJson('/api/me');
    try {
      return Me.fromJson(json);
    } on TypeError {
      throw const ApiException(200, 'BAD_RESPONSE', 'Unexpected response from the server.');
    }
  }

  /// Sends the Firebase ID token. On 401 TOKEN_EXPIRED it refreshes the token
  /// once and retries once; any other failure is thrown as [ApiException].
  Future<Map<String, dynamic>> _getJson(String path) async {
    var response = await _send(path, forceRefresh: false);
    if (response.statusCode == 401 &&
        _errorOf(response)?.code == 'TOKEN_EXPIRED') {
      response = await _send(path, forceRefresh: true);
    }
    if (response.statusCode != 200) {
      throw _errorOf(response) ??
          ApiException(response.statusCode, 'BAD_RESPONSE',
              'Unexpected response from the server.');
    }
    try {
      return jsonDecode(response.body) as Map<String, dynamic>;
    } on FormatException {
      throw const ApiException(200, 'BAD_RESPONSE', 'Unexpected response from the server.');
    } on TypeError {
      throw const ApiException(200, 'BAD_RESPONSE', 'Unexpected response from the server.');
    }
  }

  Future<http.Response> _send(String path, {required bool forceRefresh}) async {
    final String? token;
    try {
      token = await _auth.idToken(forceRefresh: forceRefresh);
    } on SessionEnded {
      throw const ApiException(401, 'UNAUTHENTICATED', 'Your session has ended. Sign in again.');
    } on AuthFailure catch (e) {
      throw ApiException(null, 'NETWORK', e.message);
    }
    if (token == null) {
      throw const ApiException(401, 'UNAUTHENTICATED', 'Sign-in required.');
    }
    try {
      return await _client.get(
        Uri.parse('$baseUrl$path'),
        headers: {'Authorization': 'Bearer $token', 'Accept': 'application/json'},
      ).timeout(timeout);
    } on TimeoutException {
      throw const ApiException(null, 'NETWORK', 'The server took too long to answer. Try again.');
    } on http.ClientException {
      throw const ApiException(null, 'NETWORK', 'Could not reach the server. Check your connection.');
    }
  }

  /// Parses `{ "error": { "code", "message" } }`, or null if the body is not that shape.
  static ApiException? _errorOf(http.Response response) {
    try {
      final body = jsonDecode(response.body);
      if (body is Map<String, dynamic> && body['error'] is Map<String, dynamic>) {
        final error = body['error'] as Map<String, dynamic>;
        return ApiException(
          response.statusCode,
          (error['code'] as String?) ?? 'UNKNOWN',
          (error['message'] as String?) ?? 'Something went wrong.',
        );
      }
    } on FormatException {
      // not JSON
    }
    return null;
  }
}
