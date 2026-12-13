# Validation

## Local checks available without Android SDK

```sh
python3 scripts/check_project.py
```

This parses XML/JSON, verifies the wrapper archive, checks required files and basic security invariants. It is **not** a compilation, Android lint run, SQL execution test, or security audit.

## Android build

JDK 17 + SDK 35 required:

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

## Two-account acceptance checklist (dedicated Supabase project)

- Unconfigured build: clear setup explanation, no invented candles, login blocked gracefully.
- Google login: cancel/retry, cold and warm callbacks, rotate device, background/foreground; provider-only login.
- Restart app: session persists encrypted, expired token refreshes, invalid refresh token reports error.
- New profiles exist with Google metadata and distinct usernames. Reject invalid/duplicate usernames.
- A starts chat with B by username. A/B see text updates over Realtime; a third user C sees neither room nor content via REST or Realtime.
- Repeated A↔B requests produce one direct room. Empty/self/missing username fails.
- Send empty/8001-character message: client or DB rejects. Edit/delete own messages works; B cannot edit/delete A's messages.
- Attempt PATCH changing sender, room, created_at or chart: permission denied. Direct membership/role writes denied.
- Create public group, discover from B, join, exchange text. Private groups cannot be discovered or self-joined by C.
- Background/resume and network loss: status reports disconnect, Refresh reconnects. JWT expiry reconnect behavior recorded.
- Share XAUUSD/4h context; recipient taps and opens matching workspace with NOT CONNECTED state. No quote or snapshot is claimed.
- Logout clears local session even offline. Deletion confirmation + successful RPC removes identity, own messages, memberships and device tokens. Re-login creates a fresh profile.
- Optional Firebase configured: token registration succeeds; signed-out client suppresses notifications. Data-only FCM message while signed in yields generic notification when permission is granted.
- Verify font scaling, TalkBack, API 26 and API 35 edge-to-edge/insets, keyboard, low-bandwidth, no Firebase config.

## Database tests before release

Run migration on a fresh project then test each RLS policy using real authenticated A/B/C JWTs, not SQL-editor service-role access. Include anonymous denial, cross-room attempts, private membership escalation, duplicate direct-room concurrency, channel posting rules and account-deletion cascades. No live migration has been applied or SQL integration suite run by this change.

## Checks performed in the coding environment

- Offline project structure/XML/wrapper checks: passed.
- Java source parsing (`javalang`): all six Java files passed syntax parsing (not type checking).
- PostgreSQL migration parsing (`pglast`): 43 statements parsed (not executed).
- `git diff --check`: passed.
- Android build, JUnit execution, Android lint, emulator and live Supabase/FCM tests: not run; JDK and Android SDK are not installed in this environment.

## Subsequent GitHub Actions verification

Source commit `9908f1b` passed `testDebugUnitTest lintDebug assembleDebug` on Ubuntu 24.04 / JDK 17 / preinstalled Android SDK 35.

- Verified run: https://github.com/LeonHartDev/Exclypt/actions/runs/49045413464
- Debug APK artifact: `synora-debug` (contains `app-debug.apk`; unconfigured Supabase/Firebase).
- Test/lint reports and Gradle log are uploaded as a separate artifact.
- Fixed fatal lint findings by using named orientation constants and explicit XML navigation orientation; no lint baseline or error suppression was added.
- Device/emulator, OAuth, database migration/RLS, FCM, and licensed-market-data integration tests remain unperformed. Passing CI does not verify those integrations.
