import 'package:flutter/material.dart';

import 'api/api_client.dart';
import 'auth/auth_service.dart';
import 'screens/home_screen.dart';
import 'screens/sign_in_screen.dart';

/// Brand accent (docs/DESIGN.md).
const _accent = Color(0xFF0F766E);

/// The whole app, independent of Firebase setup so widget tests can use fakes.
class PaydayApp extends StatelessWidget {
  const PaydayApp({super.key, required this.auth, required this.api});

  final AuthService auth;
  final ApiClient api;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'PayDay',
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: _accent),
        inputDecorationTheme: const InputDecorationTheme(border: OutlineInputBorder()),
      ),
      darkTheme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: _accent, brightness: Brightness.dark),
        inputDecorationTheme: const InputDecorationTheme(border: OutlineInputBorder()),
      ),
      home: StreamBuilder<AuthUser?>(
        stream: auth.authStateChanges(),
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting) {
            return const Scaffold(body: Center(child: CircularProgressIndicator()));
          }
          final user = snapshot.data;
          if (user == null) return SignInScreen(auth: auth);
          // Keyed by uid so switching accounts reloads /api/me.
          return HomeScreen(key: ValueKey(user.uid), auth: auth, api: api);
        },
      ),
    );
  }
}
