package ps.reso.instaeclipse.fullbackup;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/** Keeps the app alive while a full backup or restore runs: Instagram is in front for a part of it. */
public class FullBackupService extends Service {
    private static final String CHANNEL = "ie_full_backup";
    private static final int RUNNING = 0x49454642, RESULT = 0x49454643; // "IEFB"
    private boolean working;

    static void start(Context ctx) {
        try {
            ctx.startForegroundService(new Intent(ctx, FullBackupService.class));
        } catch (RuntimeException refused) {
            // Only from a visible screen, so this shouldn't happen; without the service it still runs.
            ModuleLog.error("(InstaEclipse | FullBackup) service refused: " + refused.getClass().getSimpleName());
            FullBackupJob job = FullBackupJob.waiting();
            if (job != null) new Thread(job::run, "ie-full-backup").start();
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** Android 15 gives this kind of service six hours a day, and closes the app when it goes on. */
    @Override public void onTimeout(int startId, int type) { FullBackupJob.cancel(); stopSelf(); }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForeground(RUNNING, notification(getString(R.string.fb_running), true));
        } catch (RuntimeException refused) {
            ModuleLog.error("(InstaEclipse | FullBackup) foreground refused: " + refused.getClass().getSimpleName());
        }
        FullBackupJob job = FullBackupJob.waiting();
        if (job == null || !FullBackupJob.state().running()) { if (!working) stopSelf(); return START_NOT_STICKY; }
        if (working) return START_NOT_STICKY;
        run(job);
        return START_NOT_STICKY;
    }

    private void run(FullBackupJob job) {
        working = true;
        getSystemService(NotificationManager.class).cancel(RESULT);
        new Thread(() -> {
            job.run();
            new android.os.Handler(getMainLooper()).post(() -> {
                working = false;
                // The restore can be agreed to before this ran: its start found the service still busy.
                FullBackupJob next = FullBackupJob.waiting();
                if (next != null && next != job && FullBackupJob.state().running()) { run(next); return; }
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
                FullBackupJob.State end = FullBackupJob.state();
                if (end.error == FullBackupJob.Error.CANCELLED || end.kind == FullBackupJob.Kind.CHECK) return;
                try {
                    getSystemService(NotificationManager.class).notify(RESULT, notification(getString(
                            end.phase == FullBackupJob.Phase.FAILED ? R.string.fb_failed_title
                                    : end.kind == FullBackupJob.Kind.BACKUP ? R.string.fb_saved_title : R.string.fb_restored_title), false));
                } catch (RuntimeException ignored) { }
            });
        }, "ie-full-backup").start();
    }

    private Notification notification(String text, boolean running) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, getString(R.string.fb_title), NotificationManager.IMPORTANCE_DEFAULT);
        channel.setSound(null, null);
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, FullBackupActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_instaeclipse)
                .setContentTitle(getString(R.string.fb_title)).setContentText(text).setContentIntent(open)
                .setOngoing(running).setAutoCancel(!running).setOnlyAlertOnce(true);
        if (running) b.setProgress(0, 0, true);
        return b.build();
    }
}
