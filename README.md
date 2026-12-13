# SYNORA · Android

A native **Java + XML** Android MVP for a trader messaging ecosystem. Dark navy surfaces, mint accents, native conversation screens, Google-only authentication, and a dedicated TradingView Lightweight Charts workspace. No fabricated quotes, candles, balances, members, or messages.

## Current scope — v0.1

Implemented in source; **debug build, unit tests, and lint verified in GitHub Actions; not yet device-tested**:

- Gradle Android app, min Android 8 / API 26, target API 35, Java 17.
- Google OAuth via Supabase in a Custom Tab, PKCE code exchange, Android Keystore AES-GCM session persistence and refresh-token rotation support.
- Automatic profile creation in SQL, Google avatar URL storage, unique editable username.
- Direct conversation creation by username; public group creation, discovery, and joining.
- Conversation title search; last 100 text messages, send, copy, edit/delete own messages.
- Supabase Realtime message subscriptions with heartbeat and manual reconnect. Resume reconnects subscriptions; a long-running connection currently needs manual reconnect after JWT expiry.
- Share symbol/timeframe context to an existing conversation and open it in the chart workspace.
- Local, vendored Lightweight Charts 4.2.3 candlestick engine, zoom/pan/crosshair capability. **Empty chart by design:** no licensed feed is configured.
- Logout, account deletion RPC with database cascades, optional FCM token registration and a generic data-message notification receiver. No push sender is deployed.
- RLS-protected schema, narrowly granted RPCs, member-only message access; no service-role key in the app.

### Not implemented yet

Media/Storage uploads, video/documents/voice recording, replies/forwarding/reactions, read receipts, typing/presence/last-seen, pins, avatars rendered in UI, message pagination, private-group invites/admin UI, channels UI, watchlists, indicators/volume/drawing/Fibonacci tools, annotated snapshots, external chart deep links, analysis publishing, market data ingestion and push delivery backend. SQL supports a private group flag and channel kind, but they are not complete user-facing features. This is an MVP foundation, not a Telegram-equivalent production release.

## Build

1. Open the project in Android Studio with JDK 17 and Android SDK 35, or install those command-line tools.
2. Copy `synora.properties.example` to **`synora.properties`** (ignored by Git).
3. Set `SUPABASE_URL` and `SUPABASE_ANON_KEY` to your project URL and **publishable/anon** key. Never use a secret or service-role key.
4. Run:

   ```sh
   ./gradlew testDebugUnitTest lintDebug assembleDebug
   ```

   Windows: use `gradlew.bat`. APK output: `app/build/outputs/apk/debug/app-debug.apk`.

Without properties the APK can still build and the chart workspace can be explored, but login is explicitly disabled. The included GitHub Actions workflow builds that unconfigured debug variant on push/PR and uploads an APK artifact. A configured production build requires your own signing and CI configuration; no release keystore is included.

The coding environment has no Java or Android SDK. The debug build, JUnit tests, and Android lint subsequently **passed in GitHub Actions** for source commit `9908f1b`: [verified run](https://github.com/LeonHartDev/Exclypt/actions/runs/49045413464). Download the `synora-debug` artifact from that run to obtain `app-debug.apk` (GitHub login may be required; artifact retention applies). The APK is an unconfigured debug build, not a signed production release. Emulator/device and live-service tests remain unperformed. See `docs/TESTING.md` for acceptance steps.

## Supabase setup (dedicated project)

No connected cloud project is modified automatically. Choose/create a dedicated SYNORA project before applying the migration.

1. Review `supabase/migrations/202612120001_synora.sql`; apply it once using Supabase CLI (`supabase db push`) or SQL editor. It assumes a fresh project and the standard `supabase_realtime` publication.
2. In Google Cloud configure an OAuth **Web application** client. Set its authorized redirect URI to `https://<project-ref>.supabase.co/auth/v1/callback`. Put its client ID and secret **only in Supabase's Google provider configuration**, never in Android source or chat.
3. Enable Google in Supabase Authentication. Disable email, phone, anonymous sign-in, and every other provider. The migration also rejects new auth users whose provider isn't Google. It is intended for a fresh project, not one with unrelated existing accounts.
4. Add exact redirect URI `com.synora.app://auth/callback` to Supabase's redirect allowlist. Do not use wildcard redirects. The client exchanges a PKCE code; it does not accept tokens from a URI fragment.
5. Enable refresh token rotation in Supabase. Use an appropriate JWT expiry. Google consent/publishing settings may restrict sign-in to test users until verified.
6. Fill the ignored `synora.properties`, rebuild and test with two Google accounts.

Profiles initially use a deterministic UUID-based unique username; each user can change it from Account. Only the username is client-editable. Profiles are discoverable by authenticated users; email addresses are not copied into the profile table. Google avatar URL is stored but not yet displayed.

RLS grants access to message contents only to members, including for public communities: discovery returns just ID and title; users must explicitly join to read. Clients cannot add themselves to private rooms or escalate roles. Direct rooms are deduplicated under an advisory transaction lock. Only sender-owned message text can be updated, not ownership, timestamps, or room IDs.

Account deletion deletes auth identity/profile, sent messages, memberships, and device tokens. Group records and other members' messages remain, with `owner_id` set to NULL; owner-transfer moderation is future work. Account deletion should require recent authentication in a production release. Once media is implemented, use a server-side deletion job for Storage objects before deleting auth users.

## Market data and chart sharing

The WebView is used **only for the chart engine**, served through AndroidX `WebViewAssetLoader` on a local HTTPS origin. The rest of the app is native Java/XML. No JS-to-native bridge, remote scripts, or arbitrary WebView navigation are allowed. Lightweight Charts does not supply financial market data or the full TradingView drawing/indicator feature set.

A licensed provider has **not** been selected. A future backend must protect provider credentials, validate normalized OHLC/time series, enforce provider entitlements and redistribution terms, and attach `live`, `delayed` (with delay duration), or `simulated` plus provider/timestamp to each data response. No integration may label data live without a verified entitlement. Simulation must be explicit and opt-in; this MVP contains no simulation.

The current share action sends JSON chart context (`symbol`, `timeframe`, `data_status: not_connected`) inside a real message. It is **not** a price quote, snapshot, externally accessible link, or saved drawing analysis. Tapping it opens the same instrument/timeframe in the empty workspace.

## Optional Firebase

Register Android package `com.synora.app` in your Firebase project; place downloaded `google-services.json` in `app/` (ignored). The Google Services plugin is applied only if it exists. Enable notifications from Account on Android 13+.

FCM registration tokens are stored via a scoped RPC. The notification service handles **data messages** with generic text; do not send message bodies in notification payloads. Sending requires a trusted server/Edge Function using FCM HTTP v1, membership checks, secret-managed credentials, token cleanup, and abuse/rate limits. None of those credentials or a delivery worker are provided here. Logout clears local credentials even if remote revocation fails, and the service suppresses notifications while locally signed out; server-side per-device logout token cleanup remains production hardening work.

## Security and production gaps

- TLS for all service calls; no database/server secrets shipped.
- Session ciphertext is stored in app-private preferences, encrypted with Android Keystore; Android backup disabled.
- No E2E encryption. Supabase administrators can access stored content. Do not market this as end-to-end encrypted.
- No offline outbox/cache, anti-spam controls, reporting/moderation, privacy policy, terms flow, content scanning, or production account-deletion reauthentication yet.
- Realtime connection status and reconnect action are exposed; no automatic backoff or proactive WebSocket JWT refresh yet. Deletes may need manual refresh depending on provider filtering semantics.
- Native app does not have a browser preview; build/install the APK on a device or emulator.

## Licensing

Repository license: `LICENSE`. Lightweight Charts is Apache-2.0; the vendored license is at `app/src/main/assets/chart/LICENSE`. TradingView attribution/link is rendered below the chart. Review third-party and market-data licensing before distribution; chart-library licensing does not grant feed redistribution rights.
