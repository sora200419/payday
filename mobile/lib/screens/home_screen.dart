import 'package:flutter/material.dart';

import '../api/api_client.dart';
import '../auth/auth_service.dart';

/// Shows who the backend says you are (`GET /api/me`).
class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key, required this.auth, required this.api});

  final AuthService auth;
  final ApiClient api;

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  Me? _me;
  String? _error;
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final me = await widget.api.me();
      if (mounted) setState(() => _me = me);
    } on ApiException catch (e) {
      if (e.isUnauthorized) {
        // Token rejected even after one refresh: back to sign-in.
        await widget.auth.signOut();
        return;
      }
      if (mounted) setState(() => _error = e.message);
    } catch (_) {
      if (mounted) setState(() => _error = 'Something went wrong. Try again.');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('PayDay'),
        actions: [
          TextButton(
            key: const Key('sign-out'),
            onPressed: widget.auth.signOut,
            child: const Text('Sign out'),
          ),
        ],
      ),
      body: SafeArea(child: Padding(padding: const EdgeInsets.all(24), child: _body(context))),
    );
  }

  Widget _body(BuildContext context) {
    final theme = Theme.of(context);
    if (_loading) {
      return const Center(child: CircularProgressIndicator(key: Key('me-loading')));
    }
    if (_error != null) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(_error!, key: const Key('me-error'), textAlign: TextAlign.center),
            const SizedBox(height: 16),
            OutlinedButton(key: const Key('retry'), onPressed: _load, child: const Text('Retry')),
          ],
        ),
      );
    }
    final me = _me!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text('Signed in as', style: theme.textTheme.labelLarge),
        const SizedBox(height: 4),
        Text(me.email ?? '(no email)', key: const Key('me-email'), style: theme.textTheme.titleLarge),
        const SizedBox(height: 12),
        Chip(key: const Key('me-role'), label: Text(me.role == 'ADMIN' ? 'Admin' : 'Creator')),
      ],
    );
  }
}
