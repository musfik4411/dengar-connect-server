package app.dengar.voice;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** Foreground only, started from a visible, permission-granted activity. */
public final class MicService extends Service {
    static final String START = "app.dengar.voice.START";
    static final String STOP = "app.dengar.voice.STOP";
    static final int ID = 31;
    private static final String CHANNEL = "listening";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock cpu;
    private DengarApp app;
    private Session session;
    private boolean running;
    private int lastMessage;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        app = (DengarApp) getApplication();
        session = app.session(() -> new PhoneServices(this));
        NotificationChannel channel = new NotificationChannel(CHANNEL, getString(R.string.channel),
                NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private Notification notification(int message) {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent show = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP |
                        Intent.FLAG_ACTIVITY_CLEAR_TOP), flags);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, MicService.class).setAction(STOP), flags);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.mic)
                .setContentTitle(getString(R.string.mic_title))
                .setContentText(getString(message))
                .setContentIntent(show)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true).setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(this, R.drawable.stop),
                        getString(R.string.stop), stop).build());
        if (Build.VERSION.SDK_INT >= 31)
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) {
            if (running) session.stop();
            else stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        if (!START.equals(action) || !app.starting) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        app.starting = false;
        try {
            lastMessage = R.string.setup;
            Notification notice = notification(lastMessage);
            if (Build.VERSION.SDK_INT >= 30)
                startForeground(ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(ID, notice);
            app.owner = this;
            running = true;
            session.monitor(this::sync);
            cpu = getSystemService(PowerManager.class).newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "Dengar:Listening");
            cpu.setReferenceCounted(false);
            renew();
            session.start();
        } catch (RuntimeException denied) {
            finish();
            session.serviceFailed();
        }
        return START_NOT_STICKY;
    }

    // Limit each acquisition and renew only while this user-started session lives.
    private void renew() {
        if (!running) return;
        cpu.acquire(10 * 60_000L);
        handler.postDelayed(this::renew, 8 * 60_000L);
    }

    private void sync() {
        if (!session.active()) {
            finish();
            return;
        }
        int message = switch (session.phase()) {
            case GAP -> session.speaking() ? R.string.reading : R.string.mic_running;
            case SETUP -> R.string.setup;
            case STOPPING -> R.string.stopping;
            default -> R.string.mic_running;
        };
        if (message != lastMessage) {
            lastMessage = message;
            getSystemService(NotificationManager.class).notify(ID, notification(message));
        }
    }

    private void release() {
        running = false;
        if (app.owner == this) {
            app.owner = null;
            session.monitor(null);
        }
        handler.removeCallbacksAndMessages(null);
        if (cpu != null && cpu.isHeld()) cpu.release();
    }

    private void finish() {
        release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        boolean unexpected = running && app.owner == this;
        release();
        if (unexpected) session.interrupt();
        super.onDestroy();
    }
}
