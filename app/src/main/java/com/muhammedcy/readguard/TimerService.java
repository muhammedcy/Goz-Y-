package com.muhammedcy.readguard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Reading session: 20 min reading -> alarm -> 1 min rest -> alarm -> repeat.
 * Turns on Do Not Disturb (alarms only) while running and restores it afterwards.
 */
public class TimerService extends Service {

    public static final String ACTION_START = "com.muhammedcy.readguard.START";
    public static final String ACTION_STOP = "com.muhammedcy.readguard.STOP";
    public static final String ACTION_APPLY_DND = "com.muhammedcy.readguard.APPLY_DND";

    public static boolean useDnd(Context c) {
        return c.getSharedPreferences("service", MODE_PRIVATE).getBoolean("useDnd", true);
    }

    public static void setUseDnd(Context c, boolean on) {
        c.getSharedPreferences("service", MODE_PRIVATE).edit().putBoolean("useDnd", on).apply();
    }

    public static final long READ_MS = 20L * 60L * 1000L;
    public static final long REST_MS = 60L * 1000L;
    private static final long ALARM_RING_MS = 5000L;

    private static final String CHANNEL = "session";
    private static final int NOTIF_ID = 7;

    // Shared state read by MainActivity
    public static volatile boolean running = false;
    public static volatile boolean resting = false;
    public static volatile long phaseEnd = 0;
    public static volatile int cycles = 0;
    public static volatile boolean dndActive = false;

    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private Ringtone ringtone;
    private ToneGenerator toneGen;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            onTick();
        }
    };

    private final Runnable stopRing = new Runnable() {
        @Override
        public void run() {
            stopAlarm();
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSession();
            return START_NOT_STICKY;
        }
        if (ACTION_APPLY_DND.equals(action)) {
            if (running) {
                if (useDnd(this) && !dndActive) enableDnd();
                else if (!useDnd(this) && dndActive) restoreDnd();
            }
            return START_NOT_STICKY;
        }
        if (!running) startSession();
        return START_NOT_STICKY;
    }

    private void startSession() {
        createChannel();
        running = true;
        resting = false;
        cycles = 0;
        phaseEnd = SystemClock.elapsedRealtime() + READ_MS;

        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReadingGuard:session");
        wakeLock.acquire(8L * 60L * 60L * 1000L);

        enableDnd();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    private void onTick() {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        if (now >= phaseEnd) {
            playAlarm();
            if (!resting) {
                resting = true;
                phaseEnd = now + REST_MS;
            } else {
                resting = false;
                cycles++;
                phaseEnd = now + READ_MS;
            }
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(NOTIF_ID, buildNotification());
        h.postDelayed(tick, 1000);
    }

    private void stopSession() {
        h.removeCallbacks(tick);
        stopAlarm();
        restoreDnd();
        running = false;
        resting = false;
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (running) {
            h.removeCallbacks(tick);
            stopAlarm();
            restoreDnd();
            running = false;
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        }
        super.onDestroy();
    }

    // ---------- Do Not Disturb ----------

    private void enableDnd() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (!useDnd(this) || !nm.isNotificationPolicyAccessGranted()) {
            dndActive = false;
            return;
        }
        SharedPreferences sp = getSharedPreferences("service", MODE_PRIVATE);
        sp.edit().putInt("prevFilter", nm.getCurrentInterruptionFilter()).apply();
        // "Alarms only": blocks calls, messages and notifications, but our alarm still rings.
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS);
        dndActive = true;
    }

    private void restoreDnd() {
        if (!dndActive) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.isNotificationPolicyAccessGranted()) {
            int prev = getSharedPreferences("service", MODE_PRIVATE)
                    .getInt("prevFilter", NotificationManager.INTERRUPTION_FILTER_ALL);
            if (prev == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
                prev = NotificationManager.INTERRUPTION_FILTER_ALL;
            }
            nm.setInterruptionFilter(prev);
        }
        dndActive = false;
    }

    // ---------- Alarm sound ----------

    private void playAlarm() {
        stopAlarm();
        boolean played = false;
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (uri != null) {
                ringtone = RingtoneManager.getRingtone(this, uri);
                if (ringtone != null) {
                    ringtone.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                    ringtone.play();
                    played = true;
                }
            }
        } catch (Exception ignored) {
        }
        if (!played) {
            try {
                toneGen = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
                toneGen.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, (int) ALARM_RING_MS);
            } catch (Exception ignored) {
            }
        }
        try {
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 300, 600, 300, 600}, -1));
        } catch (Exception ignored) {
        }
        h.postDelayed(stopRing, ALARM_RING_MS);
    }

    private void stopAlarm() {
        h.removeCallbacks(stopRing);
        try {
            if (ringtone != null && ringtone.isPlaying()) ringtone.stop();
        } catch (Exception ignored) {
        }
        ringtone = null;
        if (toneGen != null) {
            try {
                toneGen.release();
            } catch (Exception ignored) {
            }
            toneGen = null;
        }
    }

    // ---------- Notification ----------

    private void createChannel() {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Reading session",
                NotificationManager.IMPORTANCE_LOW);
        ch.setSound(null, null);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        long left = Math.max(0, phaseEnd - SystemClock.elapsedRealtime());
        String title = resting ? "Rest — look far away" : "Reading";
        String text = MainActivity.formatTime(left) + " left · round " + (cycles + 1)
                + (dndActive ? " · Do Not Disturb on" : "");

        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, TimerService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stat), "Stop", stop).build())
                .build();
    }
}
