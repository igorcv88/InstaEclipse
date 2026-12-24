package ps.reso.instaeclipse.utils.patcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Keeps a patch going while InstaEclipse is in the background or the screen is off: a dataSync
 * foreground service with the step and its progress, a Stop button, and afterwards a "ready to
 * install" (or "stopped") notification when the patcher screen isn't in front. The work itself
 * stays in {@link ApkPatchWorker}; this only tells Android that the app is busy for the user.
 * Without the notification permission it still runs, the notification just isn't shown.
 */
public final class PatchService extends Service {
    static final String CHANNEL = "patcher";
    static final int NOTE_RUN = 7301;
    static final int NOTE_DONE = 7302;
    static final String ACTION_STOP = "ps.reso.instaeclipse.patcher.STOP";
    /** Android drops notification updates sent faster than a few per second. */
    private static final long UPDATE_EVERY_MS = 700;

    private static volatile boolean running;
    private static long lastUpdate;

    /** Called when patching starts, while the patcher screen is in front (Android 12+ needs that). */
    static void start(Context ctx) {
        Context app = ctx.getApplicationContext();
        try {
            Intent i = new Intent(app, PatchService.class);
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i);
            else app.startService(i);
        } catch (RuntimeException e) {
            // The patch still runs; it may only pause while the app is in the background.
            ModuleLog.error("[patcher] background service refused: " + e.getClass().getSimpleName());
        }
    }

    /** The step or its progress moved: the notification follows, a few times a second at most. */
    static void update(Context ctx, PatchFlow flow, boolean now) {
        if (!running) return;
        long at = SystemClock.elapsedRealtime();
        if (!now && at - lastUpdate < UPDATE_EVERY_MS) return;
        lastUpdate = at;
        notify(ctx, NOTE_RUN, running(ctx, flow));
    }

    /**
     * Patching ended: the service goes, and when nobody looks at the patcher screen a notification
     * says how it went. {@code title} 0 means nothing to tell (the user stopped it).
     */
    static void finished(Context ctx, PatchFlow flow, int title, @Nullable String text) {
        Context app = ctx.getApplicationContext();
        // Not in front yet: it stops itself right after showing its notification (stopping it
        // before that would break Android's startForegroundService rule on older versions).
        if (running) {
            try {
                app.stopService(new Intent(app, PatchService.class));
            } catch (RuntimeException ignored) { }
        }
        running = false;
        cancel(app, NOTE_RUN);
        if (title == 0 || flow.visible) return;
        channel(app);
        Notification.Builder b = builder(app)
                .setContentTitle(app.getString(title))
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open(app))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);
        notify(app, NOTE_DONE, b.build());
    }

    /** The patcher screen is in front: the result notification has done its job. */
    static void seen(Context ctx) {
        cancel(ctx.getApplicationContext(), NOTE_DONE);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        PatchFlow flow = PatchFlow.peek();
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            if (flow != null) flow.stopNow();
            return START_NOT_STICKY;
        }
        // Started with startForegroundService: Android wants the notification even when there is
        // nothing left to do, so show it first, then leave.
        boolean shown = enterForeground(flow);
        if (!shown || flow == null || flow.worker == null) {
            running = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        // A patch must not start again by itself after Android closed the app; the screen offers that.
        return START_NOT_STICKY;
    }

    private boolean enterForeground(@Nullable PatchFlow flow) {
        try {
            Notification n = running(this, flow);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTE_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTE_RUN, n);
            }
            return true;
        } catch (RuntimeException refused) { // ForegroundServiceStartNotAllowedException (API 31+)
            ModuleLog.error("[patcher] foreground start refused: " + refused.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Android 15+: a dataSync service gets about 6 hours a day. A patch takes minutes, so this only
     * comes after a very long day of other work; stop cleanly instead of being killed.
     * Not annotated @Override so it also compiles against older SDKs; Android still calls it.
     */
    public void onTimeout(int startId, int fgsType) {
        ModuleLog.error("[patcher] Android's time limit for background work was reached; stopping the patch");
        PatchFlow flow = PatchFlow.peek();
        if (flow != null) flow.timedOut();
        running = false;
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (RuntimeException ignored) { }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------------ notifications

    private static Notification running(Context ctx, @Nullable PatchFlow flow) {
        channel(ctx);
        Notification.Builder b = builder(ctx)
                .setContentTitle(ctx.getString(R.string.patch_note_running))
                .setContentIntent(open(ctx))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_PROGRESS);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (flow != null && flow.ask != null) {
            b.setContentText(ctx.getString(R.string.patch_note_waiting));
            b.setProgress(0, 0, false);
        } else if (flow != null) {
            b.setContentText(flow.nowText(ctx));
            int percent = flow.percent;
            b.setProgress(100, Math.max(0, percent), percent < 0);
        } else {
            b.setProgress(0, 0, true);
        }
        if (flow != null && flow.worker != null && !flow.stopping) {
            Intent stop = new Intent(ctx, PatchService.class).setAction(ACTION_STOP);
            PendingIntent pi = PendingIntent.getService(ctx, 1, stop,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new Notification.Action.Builder(null, ctx.getString(R.string.patch_cancel), pi).build());
        }
        return b.build();
    }

    private static PendingIntent open(Context ctx) {
        Intent i = new Intent(ctx, PatcherActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, 2, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Builder builder(Context ctx) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL) : new Notification.Builder(ctx);
        return b.setSmallIcon(R.drawable.ic_stat_instaeclipse)
                .setColor(ctx.getColor(R.color.ie_notification));
    }

    private static void channel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
            NotificationChannel c = new NotificationChannel(CHANNEL,
                    ctx.getString(R.string.patch_note_channel), NotificationManager.IMPORTANCE_LOW);
            c.setDescription(ctx.getString(R.string.patch_note_channel_desc));
            c.setSound(null, null);
            c.setShowBadge(false);
            nm.createNotificationChannel(c);
        } catch (RuntimeException ignored) { }
    }

    private static void notify(Context ctx, int id, Notification n) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            // Without the notification permission this does nothing; patching goes on.
            if (nm != null) nm.notify(id, n);
        } catch (RuntimeException ignored) { }
    }

    private static void cancel(Context ctx, int id) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(id);
        } catch (RuntimeException ignored) { }
    }
}
