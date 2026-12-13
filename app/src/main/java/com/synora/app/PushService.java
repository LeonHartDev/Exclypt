package com.synora.app;

import android.Manifest;
import android.app.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import androidx.core.app.NotificationCompat;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import org.json.JSONObject;

/** Notification bodies are intentionally generic; message contents stay out of lock-screen previews. */
public class PushService extends FirebaseMessagingService {
    @Override public void onNewToken(String token) {
        SupabaseClient api = new SupabaseClient(new SessionStore(this));
        if(api.signedIn())try{api.request("/rest/v1/rpc/register_device","POST",new JSONObject().put("p_token",token),(data,error)->{});}catch(Exception ignored){}
    }
    @Override public void onMessageReceived(RemoteMessage message) {
        if(!new SupabaseClient(new SessionStore(this)).signedIn())return;
        if(android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("messages","Messages",NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify((int)(System.currentTimeMillis()%Integer.MAX_VALUE),new NotificationCompat.Builder(this,"messages").setSmallIcon(R.drawable.ic_synora).setContentTitle("SYNORA").setContentText("You have a new message").setAutoCancel(true).setContentIntent(open).build());
    }
}
