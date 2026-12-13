package com.synora.app;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import android.webkit.WebView;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewClientCompat;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import org.json.*;

public class MainActivity extends AppCompatActivity {
    private SupabaseClient api;
    private LinearLayout content, nav, messages;
    private WebView web;
    private TextView connection;
    private String tab = "Chats", conversation = "", symbol = "XAUUSD", timeframe = "1h";
    private int generation;
    private static final int TEXT = Color.rgb(237,242,251), MUTED = Color.rgb(145,161,185), MINT = Color.rgb(101,228,192);
    @Override public void onCreate(Bundle state) {
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(state); setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root), (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(dp(20) + bars.left, dp(12) + bars.top, dp(20) + bars.right, bars.bottom); return insets;
        });
        api = new SupabaseClient(new SessionStore(this));
        content = findViewById(R.id.content); nav = findViewById(R.id.navigation);
        findViewById(R.id.account).setOnClickListener(v -> account());
        for (String name : new String[]{"Chats", "Charts", "Community"}) {
            TextView item = label(name, 13, MUTED); item.setGravity(android.view.Gravity.CENTER);
            nav.addView(item, new LinearLayout.LayoutParams(0, dp(56), 1)); item.setOnClickListener(v -> show(name));
        }
        if (state != null) { symbol = state.getString("symbol", "XAUUSD"); timeframe = state.getString("timeframe", "1h"); tab = state.getString("tab", "Chats"); }
        if (!callback(getIntent())) show(tab);
    }
    @Override protected void onSaveInstanceState(Bundle state) { super.onSaveInstanceState(state); state.putString("symbol", symbol); state.putString("timeframe", timeframe); state.putString("tab", tab); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); callback(intent); }
    private boolean callback(Intent intent) {
        Uri uri = intent.getData();
        if (uri == null || !"com.synora.app".equals(uri.getScheme()) || !"auth".equals(uri.getHost()) || !"/callback".equals(uri.getPath())) return false;
        intent.setData(null); reset(); title("Connecting your account", "Secure Google sign-in");
        api.exchange(uri, (data, error) -> { if (error != null) error(error); show(tab); registerPush(); }); return true;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView label(String text, int size, int color) { TextView v = new TextView(this); v.setText(text); v.setTextSize(size); v.setTextColor(color); v.setPadding(0, dp(8), 0, dp(8)); return v; }
    private void title(String heading, String sub) { content.addView(label(heading, 30, TEXT)); content.addView(label(sub, 14, MUTED)); }
    private void note(String text) { content.addView(label(text, 14, MUTED)); }
    private void button(String text, Runnable action) { Button b = new com.google.android.material.button.MaterialButton(this); b.setText(text); b.setAllCaps(false); content.addView(b); b.setOnClickListener(v -> action.run()); }
    private EditText input(String hint) { EditText v = new EditText(this); v.setHint(hint); v.setTextColor(TEXT); v.setHintTextColor(MUTED); v.setSingleLine(true); content.addView(v); return v; }
    private void card(String heading, String sub, Runnable action) {
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(18), dp(10), dp(18), dp(10)); card.setBackgroundResource(R.drawable.panel);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, dp(8), 0, dp(4)); content.addView(card, p);
        card.addView(label(heading, 17, TEXT)); card.addView(label(sub, 13, MUTED)); card.setOnClickListener(v -> action.run());
    }
    private void reset() { generation++; conversation = ""; api.stopRealtime(); if (web != null) { web.destroy(); web = null; } content.removeAllViews(); }
    private void show(String name) {
        tab = name; reset();
        for (int i = 0; i < nav.getChildCount(); i++) { TextView item = (TextView) nav.getChildAt(i); item.setTextColor(item.getText().toString().equals(tab) ? MINT : MUTED); }
        if (name.equals("Charts")) { charts(); return; }
        title(name.equals("Chats") ? "Your conversations" : "Find your people", name.equals("Chats") ? "Where conversations become conviction." : "A shared edge. A stronger community.");
        if (!api.signedIn()) { welcome(); return; }
        if (name.equals("Chats")) chats(); else communities();
    }
    private void welcome() {
        card("One ecosystem. Your edge.", "Connect with traders. Share your perspective.\nKeep every analysis in the conversation.", () -> show("Charts"));
        note(api.configured() ? "Sign in with Google to join the conversation." : "Setup required · Supabase has not been configured. You can explore the chart workspace now.");
        button("Continue with Google", this::login);
        note("Google login only · No passwords\nBy using SYNORA, remember: shared ideas are not financial advice.");
    }
    private void login() {
        if (!api.configured()) { new AlertDialog.Builder(this).setTitle("Connect Supabase").setMessage("Copy synora.properties.example to synora.properties and configure your project. See README for Google OAuth setup.").setPositiveButton("OK", null).show(); return; }
        try { new CustomTabsIntent.Builder().build().launchUrl(this, api.googleLogin()); } catch (Exception e) { error(e); }
    }
    private void chats() {
        EditText search = input("Search conversations");
        button("+ New conversation", () -> newConversation(false));
        LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); content.addView(list);
        int ticket = generation;
        api.request("/rest/v1/conversations?select=*&order=created_at.desc", "GET", null, (data, err) -> {
            if (ticket != generation) return; if (err != null) { error(err); note("Could not load conversations. Check your connection."); button("Try again", () -> show("Chats")); return; }
            try {
                JSONArray rows = new JSONArray(data);
                Runnable render = () -> {
                    list.removeAllViews();
                    for (int i = 0; i < rows.length(); i++) {
                        JSONObject row = rows.optJSONObject(i); if (!row.optString("title").toLowerCase(java.util.Locale.ROOT).contains(search.getText().toString().toLowerCase(java.util.Locale.ROOT))) continue;
                        TextView item = label(row.optString("title") + "\n" + row.optString("kind") + " · Tap to open", 17, TEXT); item.setBackgroundResource(R.drawable.panel); item.setPadding(dp(16), dp(16), dp(16), dp(16));
                        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(10); list.addView(item, p);
                        item.setOnClickListener(v -> openConversation(row.optString("id"), row.optString("title")));
                    }
                    if (list.getChildCount() == 0) list.addView(label("No conversations yet. Start with a trader’s username.", 15, MUTED));
                };
                search.addTextChangedListener(new TextWatcher() { public void beforeTextChanged(CharSequence s,int a,int c,int f) {} public void onTextChanged(CharSequence s,int a,int b,int c) { render.run(); } public void afterTextChanged(Editable e) {} }); render.run();
            } catch (Exception e) { error(e); }
        });
    }
    private void newConversation(boolean group) {
        EditText field = new EditText(this); field.setHint(group ? "Community name" : "Exact username"); field.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle(group ? "Create public community" : "New direct conversation").setView(field).setNegativeButton("Cancel", null).setPositiveButton("Create", (d,w) -> {
            try {
                JSONObject body = group ? new JSONObject().put("p_title", field.getText().toString().trim()).put("p_public", true) : new JSONObject().put("p_username", field.getText().toString().trim());
                api.request("/rest/v1/rpc/" + (group ? "create_community" : "start_direct"), "POST", body, (data, err) -> {
                    if (err != null) { error(err); return; } show(group ? "Community" : "Chats");
                });
            } catch (Exception e) { error(e); }
        }).show();
    }
    private void openConversation(String id, String name) {
        reset(); conversation = id; title(name, "Private conversation · Members only");
        connection = label("Connecting to Realtime…", 12, MINT); content.addView(connection);
        button("← All conversations", () -> show("Chats"));
        button("Refresh / reconnect", () -> openConversation(id, name));
        messages = new LinearLayout(this); messages.setOrientation(LinearLayout.VERTICAL); content.addView(messages);
        EditText compose = input("Write a message…"); compose.setSingleLine(false); compose.setMaxLines(5);
        Button send = new com.google.android.material.button.MaterialButton(this); send.setText("Send message"); content.addView(send);
        send.setOnClickListener(v -> {
            String text = compose.getText().toString().trim(); if (!InputRules.validMessage(text)) { compose.setError("Use 1–8000 characters"); return; }
            try { send.setEnabled(false); api.request("/rest/v1/messages", "POST", new JSONObject().put("conversation_id", id).put("sender_id", api.userId()).put("body", text), (data, err) -> {
                send.setEnabled(true); if (err != null) error(err); else { compose.setText(""); loadMessages(id); }
            }); } catch (Exception e) { send.setEnabled(true); error(e); }
        });
        loadMessages(id); api.subscribe(id, () -> loadMessages(id), status -> { if (id.equals(conversation)) connection.setText(status); });
    }
    private void loadMessages(String id) {
        api.request("/rest/v1/messages?conversation_id=eq." + Uri.encode(id) + "&select=*&order=created_at.desc&limit=100", "GET", null, (data, err) -> {
            if (!id.equals(conversation)) return; if (err != null) { error(err); return; }
            try {
                JSONArray rows = new JSONArray(data); messages.removeAllViews();
                if (rows.length() == 0) messages.addView(label("A new conversation starts here.", 15, MUTED));
                for (int i = rows.length()-1; i >= 0; i--) {
                    JSONObject row = rows.getJSONObject(i); boolean own = api.userId().equals(row.optString("sender_id"));
                    JSONObject chart = row.optJSONObject("chart");
                    String body = (own ? "You" : "Trader " + row.optString("sender_id").substring(0,8)) + " · " + row.optString("created_at").replace('T',' ').substring(0,16) + "\n" + row.optString("body");
                    if (chart != null) body += "\n↗ " + chart.optString("symbol") + " · " + chart.optString("timeframe") + " · Open chart";
                    TextView bubble = label(body, 15, own ? MINT : TEXT); bubble.setPadding(dp(14),dp(10),dp(14),dp(10)); bubble.setBackgroundResource(R.drawable.panel);
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2); p.bottomMargin = dp(8); messages.addView(bubble,p);
                    bubble.setOnLongClickListener(v -> { messageActions(row, own); return true; });
                    if (chart != null) bubble.setOnClickListener(v -> { symbol = chart.optString("symbol", "XAUUSD"); timeframe = chart.optString("timeframe", "1h"); show("Charts"); });
                }
            } catch (Exception e) { error(e); }
        });
    }
    private void messageActions(JSONObject row, boolean own) {
        String[] actions = own ? new String[]{"Copy text", "Edit message", "Delete message"} : new String[]{"Copy text"};
        new AlertDialog.Builder(this).setItems(actions, (dialog, which) -> {
            if (which == 0) { ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Message", row.optString("body"))); return; }
            if (which == 2) { new AlertDialog.Builder(this).setTitle("Delete message for everyone?").setNegativeButton("Cancel",null).setPositiveButton("Delete", (d,w) -> mutateMessage(row.optString("id"), "DELETE", null)).show(); return; }
            EditText field = new EditText(this); field.setText(row.optString("body"));
            new AlertDialog.Builder(this).setTitle("Edit message").setView(field).setNegativeButton("Cancel",null).setPositiveButton("Save", (d,w) -> {
                try { String text = field.getText().toString().trim(); if (!InputRules.validMessage(text)) { Toast.makeText(this,"Use 1–8000 characters",Toast.LENGTH_LONG).show(); return; } mutateMessage(row.optString("id"), "PATCH", new JSONObject().put("body", text)); } catch (Exception e) { error(e); }
            }).show();
        }).show();
    }
    private void mutateMessage(String id, String method, JSONObject body) {
        String room = conversation; api.request("/rest/v1/messages?id=eq." + Uri.encode(id), method, body, (data,err) -> { if (err != null) error(err); else if (room.equals(conversation)) loadMessages(room); });
    }
    private void communities() {
        button("+ Create public community", () -> newConversation(true));
        note("Discover public trader groups. Private groups are never listed here."); int ticket = generation;
        api.request("/rest/v1/rpc/discover_communities", "POST", null, (data,err) -> {
            if (ticket != generation) return; if (err != null) { error(err); return; }
            try {
                JSONArray rows = new JSONArray(data); if (rows.length()==0) note("Be the first to create a community.");
                for (int i=0;i<rows.length();i++) {
                    JSONObject row = rows.getJSONObject(i);
                    card(row.optString("title"), "PUBLIC GROUP · Tap to join / open", () -> {
                        try { api.request("/rest/v1/rpc/join_community", "POST", new JSONObject().put("p_id", row.optString("id")), (r,e) -> { if(e!=null) error(e); else openConversation(row.optString("id"),row.optString("title")); }); } catch(Exception e) { error(e); }
                    });
                }
            } catch (Exception e) { error(e); }
        });
    }
    private void charts() {
        title("Market workspace", "Analyze. Annotate. Start a conversation.");
        TextView badge = label("● NOT CONNECTED · No market data", 13, MINT); content.addView(badge);
        Spinner symbols = new Spinner(this); String[] available = {"XAUUSD","EURUSD","GBPUSD","SPX","BTCUSD","ETHUSD"};
        symbols.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,available)); content.addView(symbols);
        for(int i=0;i<available.length;i++) if(available[i].equals(symbol)) symbols.setSelection(i);
        symbols.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() { public void onNothingSelected(android.widget.AdapterView<?> a) {} public void onItemSelected(android.widget.AdapterView<?> a,View v,int p,long i) { symbol=available[p]; } });
        LinearLayout times = new LinearLayout(this); content.addView(times);
        for(String time : new String[]{"5m","15m","1h","4h","1d"}) { TextView t=label(time,14,time.equals(timeframe)?MINT:MUTED); t.setGravity(android.view.Gravity.CENTER); times.addView(t,new LinearLayout.LayoutParams(0,dp(48),1)); t.setOnClickListener(v->{timeframe=time; for(int i=0;i<times.getChildCount();i++) ((TextView)times.getChildAt(i)).setTextColor(times.getChildAt(i)==t?MINT:MUTED);}); }
        web = new WebView(this); content.addView(web,new LinearLayout.LayoutParams(-1,dp(430)));
        WebViewAssetLoader loader = new WebViewAssetLoader.Builder().addPathHandler("/assets/",new WebViewAssetLoader.AssetsPathHandler(this)).build();
        web.setWebViewClient(new WebViewClientCompat() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request) { return loader.shouldInterceptRequest(request.getUrl()); }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request) { if ("https://www.tradingview.com/".equals(request.getUrl().toString())) startActivity(new Intent(Intent.ACTION_VIEW,request.getUrl())); return true; }
        });
        web.getSettings().setJavaScriptEnabled(true); web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false); web.getSettings().setBlockNetworkLoads(true);
        web.loadUrl("https://appassets.androidplatform.net/assets/chart/index.html");
        note("Chart engine ready. Candles, prices and volume remain empty until a licensed data provider is connected. Drawing tools and indicators are not implemented in this MVP.");
        button("Share chart context to a chat", this::shareChart);
        note("Shares symbol + timeframe, not a live price or a chart snapshot. Not financial advice.");
    }
    private void shareChart() {
        if(!api.signedIn()) { login(); return; }
        api.request("/rest/v1/conversations?select=id,title&order=created_at.desc","GET",null,(data,err)->{
            if(err!=null){error(err);return;}
            try { JSONArray rows=new JSONArray(data); if(rows.length()==0){Toast.makeText(this,"Create a conversation first",Toast.LENGTH_LONG).show();return;}
                String[] titles=new String[rows.length()];for(int i=0;i<rows.length();i++)titles[i]=rows.getJSONObject(i).optString("title");
                new AlertDialog.Builder(this).setTitle("Share "+symbol+" · "+timeframe).setItems(titles,(d,w)->{
                    try { JSONObject row=rows.getJSONObject(w); JSONObject chart=new JSONObject().put("symbol",symbol).put("timeframe",timeframe).put("data_status","not_connected");
                        api.request("/rest/v1/messages","POST",new JSONObject().put("conversation_id",row.getString("id")).put("sender_id",api.userId()).put("body","Chart context · No market data attached").put("chart",chart),(r,e)->{if(e!=null)error(e);else openConversation(row.optString("id"),row.optString("title"));});
                    }catch(Exception e){error(e);}
                }).show();
            }catch(Exception e){error(e);}
        });
    }
    private void account() {
        reset(); title("Your account", "Your identity in the SYNORA ecosystem.");
        if(!api.signedIn()){welcome();return;}
        note("Google account connected");
        EditText username=input("Unique username (3–24 lowercase characters)"); int ticket=generation;
        api.request("/rest/v1/profiles?id=eq."+api.userId()+"&select=username,display_name","GET",null,(data,err)->{
            if(ticket!=generation)return; if(err!=null){error(err);return;}
            try{JSONArray rows=new JSONArray(data);if(rows.length()>0)username.setText(rows.getJSONObject(0).optString("username"));}catch(Exception e){error(e);}
        });
        button("Save username",()->{
            String name=username.getText().toString().trim(); if(!InputRules.validUsername(name)){username.setError("Use 3–24 lowercase letters, digits or underscores; start with a letter.");return;}
            try{api.request("/rest/v1/profiles?id=eq."+api.userId(),"PATCH",new JSONObject().put("username",name),(r,e)->{if(e!=null)error(e);else Toast.makeText(this,"Username saved",Toast.LENGTH_SHORT).show();});}catch(Exception e){error(e);}
        });
        button("Enable notifications",()->{ if(android.os.Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9);registerPush();});
        note("Push token registration is available when Firebase is configured. Notification delivery requires a trusted server-side sender.");
        button("Log out",()->api.logout((r,e)->{if(e!=null)Toast.makeText(this,"Signed out on this device. Remote logout could not be confirmed.",Toast.LENGTH_LONG).show();show("Chats");}));
        button("Delete account",()->new AlertDialog.Builder(this).setTitle("Permanently delete account?").setMessage("Your profile and sent messages will be deleted. This cannot be undone.").setNegativeButton("Cancel",null).setPositiveButton("Delete permanently",(d,w)->api.request("/rest/v1/rpc/delete_my_account","POST",null,(r,e)->{if(e!=null)error(e);else{api.store.clear();show("Chats");}})).show());
    }
    private void registerPush(){
        if(!api.signedIn() || com.google.firebase.FirebaseApp.getApps(this).isEmpty())return;
        com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken().addOnSuccessListener(token->{try{api.request("/rest/v1/rpc/register_device","POST",new JSONObject().put("p_token",token),(r,e)->{});}catch(Exception ignored){}});
    }
    private void error(Exception error){if(!isFinishing())new AlertDialog.Builder(this).setTitle("Couldn’t complete request").setMessage(error.getMessage()).setPositiveButton("OK",null).show();}
    @Override protected void onStop(){super.onStop();api.stopRealtime();}
    @Override protected void onRestart(){super.onRestart();if(!conversation.isEmpty()) { String room=conversation;api.subscribe(room,()->loadMessages(room),s->{if(room.equals(conversation))connection.setText(s);});loadMessages(room);}}
    @Override protected void onDestroy(){api.stopRealtime();if(web!=null)web.destroy();super.onDestroy();}
}
