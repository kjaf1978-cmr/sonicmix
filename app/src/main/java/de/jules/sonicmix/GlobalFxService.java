package de.jules.sonicmix;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.audiofx.AudioEffect;
import android.os.Build;
import android.os.IBinder;

import androidx.core.content.ContextCompat;

/**
 * Global mode: keeps SonicMix's effects attached to the phone's sound output while the switch is on,
 * so other apps (music, video, browser, games) are processed too ("tunnelling").
 */
public class GlobalFxService extends Service {
    static final String CHANNEL = "global_fx";
    static volatile boolean running;

    private boolean registered;
    private final BroadcastReceiver sessions = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR);
            String pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
            if (session <= 0 || getPackageName().equals(pkg)) return;
            AudioEngine eng = AudioEngine.get(context);
            if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(intent.getAction())) {
                eng.attachExternal(session, pkg);
            } else {
                eng.detachExternal(session);
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Global sound effects", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shown while SonicMix processes all sounds of the phone");
            nm.createNotificationChannel(ch);
        }
        PendingIntent pi = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("SonicMix: global sound ON")
                .setContentText("Equalizer and effects apply to all phone sounds. Tap to adjust.")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(2, n);
        }
        if (!registered) {
            IntentFilter f = new IntentFilter();
            f.addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
            f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
            ContextCompat.registerReceiver(this, sessions, f, ContextCompat.RECEIVER_EXPORTED);
            registered = true;
        }
        running = true;
        AudioEngine.get(this).setGlobal(true);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (registered) {
            try {
                unregisterReceiver(sessions);
            } catch (Throwable ignored) {
            }
            registered = false;
        }
        running = false;
        AudioEngine.get(this).setGlobal(false);
        super.onDestroy();
    }
}
