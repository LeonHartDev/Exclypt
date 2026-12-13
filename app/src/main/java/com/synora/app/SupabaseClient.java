package com.synora.app;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import okhttp3.*;

final class SupabaseClient {
    interface Result { void done(String data, Exception error); }
    final SessionStore store;
    private final OkHttpClient http = new OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(25)).build();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final String base = BuildConfig.SUPABASE_URL.replaceAll("/+$", "");
    SupabaseClient(SessionStore store) { this.store = store; }
    boolean configured() { return base.startsWith("https://") && !BuildConfig.SUPABASE_ANON_KEY.isEmpty(); }
    boolean signedIn() { return !store.session().optString("access_token").isEmpty(); }
    String userId() { return store.session().optJSONObject("user") == null ? "" : store.session().optJSONObject("user").optString("id"); }
    private String raw(String path, String method, JSONObject body, String token) throws Exception {
        if (!configured()) throw new IOException("Configure synora.properties first.");
        Request.Builder request = new Request.Builder().url(base + path).header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .header("Prefer", "return=representation");
        if (!token.isEmpty()) request.header("Authorization", "Bearer " + token);
        request.method(method, method.equals("GET") || method.equals("HEAD") ? null : RequestBody.create(body == null ? "{}" : body.toString(), MediaType.get("application/json")));
        try (Response response = http.newCall(request.build()).execute()) {
            String text = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) throw new IOException("Request failed (" + response.code() + "). Check access, connection and service configuration.");
            return text;
        }
    }
    private void saveTokens(String text) throws Exception {
        JSONObject tokens = new JSONObject(text);
        tokens.put("expires_at", System.currentTimeMillis() / 1000 + tokens.optLong("expires_in", 3600));
        store.put("tokens", tokens.toString());
    }
    private synchronized String token() throws Exception {
        JSONObject session = store.session();
        if (session.optLong("expires_at") < System.currentTimeMillis() / 1000 + 90 && !session.optString("refresh_token").isEmpty()) {
            saveTokens(raw("/auth/v1/token?grant_type=refresh_token", "POST", new JSONObject().put("refresh_token", session.getString("refresh_token")), ""));
        }
        return store.session().optString("access_token");
    }
    void request(String path, String method, JSONObject body, Result result) {
        worker.execute(() -> { try { String data = raw(path, method, body, token()); main.post(() -> result.done(data, null)); }
            catch (Exception e) { main.post(() -> result.done(null, e)); } });
    }
    Uri googleLogin() throws Exception {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        String verifier = Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        store.put("pkce", verifier);
        String challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(java.nio.charset.StandardCharsets.US_ASCII)), Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        return Uri.parse(base + "/auth/v1/authorize").buildUpon().appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", "com.synora.app://auth/callback")
            .appendQueryParameter("code_challenge", challenge).appendQueryParameter("code_challenge_method", "s256").build();
    }
    void exchange(Uri uri, Result result) {
        worker.execute(() -> { try {
            String code = uri.getQueryParameter("code"), verifier = store.get("pkce");
            if (code == null || verifier.isEmpty()) throw new IOException("Login cancelled or expired. Please try again.");
            String response = raw("/auth/v1/token?grant_type=pkce", "POST", new JSONObject().put("auth_code", code).put("code_verifier", verifier), "");
            saveTokens(response); store.put("pkce", ""); main.post(() -> result.done(response, null));
        } catch (Exception e) { main.post(() -> result.done(null, e)); } });
    }
    void logout(Result result) {
        request("/auth/v1/logout", "POST", null, (data, error) -> { store.clear(); result.done(data, error); });
    }
    private WebSocket socket;
    private Runnable heartbeat;
    private int ref;
    private volatile int realtimeGeneration;
    void stopRealtime() {
        realtimeGeneration++;
        if (heartbeat != null) main.removeCallbacks(heartbeat);
        heartbeat = null;
        if (socket != null) socket.close(1000, "Leaving conversation"); socket = null;
    }
    void subscribe(String conversationId, Runnable changed, java.util.function.Consumer<String> status) {
        stopRealtime();
        int subscription = realtimeGeneration;
        worker.execute(() -> {
            try {
                String jwt = token();
                main.post(() -> {
                    if (subscription != realtimeGeneration) return;
                    String topic = "realtime:public:messages:" + conversationId;
                    Request req = new Request.Builder().url(base.replace("https://", "wss://") + "/realtime/v1/websocket?apikey=" + Uri.encode(BuildConfig.SUPABASE_ANON_KEY) + "&vsn=1.0.0").build();
                    socket = http.newWebSocket(req, new WebSocketListener() {
                        @Override public void onOpen(WebSocket ws, Response response) {
                            try {
                                JSONObject filter = new JSONObject().put("event", "*").put("schema", "public").put("table", "messages").put("filter", "conversation_id=eq." + conversationId);
                                JSONObject payload = new JSONObject().put("access_token", jwt).put("config", new JSONObject().put("postgres_changes", new JSONArray().put(filter)));
                                ws.send(new JSONObject().put("topic", topic).put("event", "phx_join").put("payload", payload).put("ref", "1").toString());
                            } catch (Exception ignored) { }
                        }
                        @Override public void onMessage(WebSocket ws, String text) {
                            try {
                                JSONObject event = new JSONObject(text);
                                if ("postgres_changes".equals(event.optString("event"))) main.post(() -> { if (subscription == realtimeGeneration) changed.run(); });
                                if ("phx_reply".equals(event.optString("event")) && "1".equals(event.optString("ref"))) {
                                    boolean ok = "ok".equals(event.getJSONObject("payload").optString("status"));
                                    main.post(() -> { if (subscription == realtimeGeneration) status.accept(ok ? "Connected · Realtime" : "Realtime unavailable · tap Refresh"); });
                                }
                            } catch (Exception ignored) { }
                        }
                        @Override public void onFailure(WebSocket ws, Throwable t, Response response) { main.post(() -> { if (subscription == realtimeGeneration) status.accept("Disconnected · tap Refresh to reconnect"); }); }
                        @Override public void onClosed(WebSocket ws, int code, String reason) { main.post(() -> { if (subscription == realtimeGeneration) status.accept("Disconnected · tap Refresh to reconnect"); }); }
                    });
                    heartbeat = new Runnable() { @Override public void run() {
                        try { if (socket != null) socket.send(new JSONObject().put("topic", "phoenix").put("event", "heartbeat").put("payload", new JSONObject()).put("ref", String.valueOf(++ref + 1)).toString()); } catch (Exception ignored) { }
                        main.postDelayed(this, 25000);
                    }};
                    main.postDelayed(heartbeat, 25000);
                });
            } catch (Exception e) { main.post(() -> status.accept("Session unavailable · sign in again")); }
        });
    }
}
