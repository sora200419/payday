# Failures

Mishaps that forced rework, with the rule each one produced. Newest at the bottom.

### F-001 · 2026-12-06 · mvnw committed without the exec bit
- **What happened**: The first CI run (47552297557) failed in the backend job with `./mvnw: Permission denied` (exit 126). The repo was created and committed on Windows, so git stored `backend/mvnw` as `100644`. Locally `./mvnw verify` passed because Git Bash ignores the exec bit.
- **Root cause**: wrong assumption. I treated "passes locally on Windows" as proof that the Linux runner would run the same script, and didn't check the file mode git recorded.
- **Fix**: `git update-index --chmod=+x backend/mvnw` (commit 555639a; `git ls-files -s backend/mvnw` → `100755`). CI run 47552487177 is green: backend 3 tests, BUILD SUCCESS; mobile analyze + test pass.
- **Side note**: my CI watch script used `gh run list --commit <short sha>`, which matches nothing; that flag needs the full SHA. I used the run id instead.
- **Rule destination**: global ledger, merged into "CI runs exactly what runs locally" (was "CI toolchains are pinned to local versions").
- **Recurrences**: none.
