package ps.reso.instaeclipse.fullbackup;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ProviderInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.widget.Toast;


import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.core.IpcSecurity;
import ps.reso.instaeclipse.utils.core.RestartActivity;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.ipc.CompanionReceiver;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * Inside Instagram: hands over, or takes back, what InstaEclipse keeps in Instagram's own storage,
 * which the app can't read. Only on a command from the genuine app, into the pipe it names.
 */
public final class InstagramSide {
    private static final String TAG = "(InstaEclipse | FullBackup) ";
    static final String ACTION = "ps.reso.instaeclipse.ACTION_FULL_BACKUP";
    static final String EXTRA_SESSION = "session", EXTRA_RESTORE = "restore";
    /** The app repeats its command until it is heard. */
    private static String handled;

    private InstagramSide() { }

    public static void register(Context context) {
        IpcSecurity.registerCompanionOnlyReceiver(context, new CompanionReceiver() {
            @Override protected void onCommand(Context ctx, Intent intent) {
                String session = intent.getStringExtra(EXTRA_SESSION);
                if (session == null || !session.matches("[0-9a-f]{32}")) return;
                boolean restore = intent.getBooleanExtra(EXTRA_RESTORE, false);
                synchronized (InstagramSide.class) {
                    if (session.equals(handled)) return;
                    handled = session;
                }
                Context app = ctx.getApplicationContext() == null ? ctx : ctx.getApplicationContext();
                new Thread(() -> run(app, session, restore), "IE-FullBackup").start();
            }
        }, new IntentFilter(ACTION));
    }

    private static void run(Context app, String session, boolean restore) {
        SideBackup side = new SideBackup(app, true);
        boolean ok = false;
        try {
            ProviderInfo owner = app.getPackageManager().resolveContentProvider(FullBackupProvider.AUTHORITY, 0);
            if (owner == null || !CommonUtils.MY_PACKAGE_NAME.equals(owner.packageName)) throw new IOException("no app");
            toast(app, restore ? R.string.fb_ig_restoring : R.string.fb_ig_saving);
            ParcelFileDescriptor pipe = app.getContentResolver().openFileDescriptor(FullBackupProvider.uri(session), restore ? "r" : "w");
            if (pipe == null) throw new IOException("no pipe");
            if (restore) read(side, pipe);
            else try (BackupZip zip = new BackupZip(new BufferedOutputStream(
                    new ParcelFileDescriptor.AutoCloseOutputStream(pipe), 64 * 1024), true, more -> { })) {
                side.write(zip, "");
            }
            ok = true;
        } catch (Throwable t) {
            ModuleLog.error(TAG + (restore ? "restore" : "backup") + " stopped: " + t.getClass().getSimpleName());
        }
        try {
            Bundle word = new Bundle();
            word.putBoolean(FullBackupProvider.EXTRA_ERROR, !ok);
            word.putString(FullBackupProvider.EXTRA_REPORT, side.report().toString());
            app.getContentResolver().call(FullBackupProvider.uri(session), FullBackupProvider.METHOD_DONE, session, word);
        } catch (Throwable gone) {
            ModuleLog.error(TAG + "the app stopped waiting");
        }
        toast(app, !ok ? R.string.fb_ig_failed : restore ? R.string.fb_ig_restored : R.string.fb_ig_saved);
        // Every store keeps a copy in memory and would write it over the restored file.
        if (restore) new Handler(Looper.getMainLooper()).postDelayed(() -> RestartActivity.restartHost(app), 1500);
    }

    private static void read(SideBackup side, ParcelFileDescriptor pipe) throws IOException {
        boolean ended = false;
        try (InputStream raw = new BufferedInputStream(new ParcelFileDescriptor.AutoCloseInputStream(pipe), 64 * 1024);
             ZipInputStream zip = new ZipInputStream(raw)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (e.getName().equals(SideBackup.END)) ended = true;
                else side.read(e.getName(), e.getTime(), zip);
            }
            // The rest of the archive (its table of contents), so the app doesn't write into a closed pipe.
            byte[] rest = new byte[8192];
            //noinspection StatementWithEmptyBody
            while (raw.read(rest) > 0) { }
        } finally {
            side.finish();
        }
        if (!ended) throw new IOException("broke off");
    }

    private static void toast(Context app, int text) {
        new Handler(Looper.getMainLooper()).post(() -> {
            try { IeToast.makeText(app, I18n.t(app, text), Toast.LENGTH_LONG).show(); } catch (Throwable ignored) { }
        });
    }
}
