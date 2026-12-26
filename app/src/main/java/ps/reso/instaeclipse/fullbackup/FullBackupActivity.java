package ps.reso.instaeclipse.fullbackup;

import android.app.KeyguardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.glass.GlassDialogs;
import ps.reso.instaeclipse.ui.kit.Row;
import ps.reso.instaeclipse.ui.kit.RowGroup;
import ps.reso.instaeclipse.ui.kit.SubScreenActivity;
import ps.reso.instaeclipse.ui.kit.Ui;

/**
 * Full backup: warning, screen lock, password, file, and the way back. The password is asked for
 * every time and kept only while it is needed.
 */
public final class FullBackupActivity extends SubScreenActivity {
    static final int MIN_PASSWORD = 8;

    private ActivityResultLauncher<String> create;
    private ActivityResultLauncher<String[]> pick;
    private ActivityResultLauncher<Intent> unlock;
    private ActivityResultLauncher<String> notify;
    private FullBackupJob.State shown = FullBackupJob.state();
    private Row progress;
    private AlertDialog confirm;
    /** Between the password and the file it is for; not saved: after a recreation the user starts again. */
    @Nullable private char[] secret;
    private final FullBackupJob.Listener listener = state -> runOnUiThread(() -> changed(state));

    @Override
    protected void onCreate(@Nullable Bundle state) {
        create = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/octet-stream"), uri -> {
            char[] password = secret;
            secret = null;
            if (password == null) return;
            if (uri == null) Arrays.fill(password, '\0');
            else begin(FullBackupJob.Kind.BACKUP, uri, password);
        });
        pick = registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri != null) askPassword(false, uri);
        });
        unlock = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK) askPassword(true, null);
        });
        notify = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> { });
        super.onCreate(state);
        // A password is typed here.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override protected void onStart() { super.onStart(); FullBackupJob.listen(listener); }

    @Override protected void onStop() { FullBackupJob.unlisten(listener); super.onStop(); }

    @Override
    protected void onDestroy() {
        if (confirm != null) confirm.dismiss();
        if (secret != null) Arrays.fill(secret, '\0');
        // Left without an answer: the password isn't kept for it.
        if (isFinishing() && FullBackupJob.state().phase == FullBackupJob.Phase.CONFIRM) FullBackupJob.reset();
        super.onDestroy();
    }

    @NonNull @Override protected CharSequence title() { return getString(R.string.fb_title); }

    @Nullable @Override protected CharSequence note() { return getString(R.string.fb_note); }

    private void changed(FullBackupJob.State now) {
        if (isFinishing() || isDestroyed()) return;
        boolean same = shown != null && shown.phase == now.phase && shown.kind == now.kind;
        shown = now;
        if (now.running()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (same && now.running() && progress != null) progress.support(progressText(now));
        else rebuild();
        if (now.phase == FullBackupJob.Phase.CONFIRM) askRestore(now.info);
    }

    @Override
    protected void build(@NonNull LinearLayout screen, @Nullable Bundle state) {
        progress = null;
        FullBackupJob.State now = shown;
        if (now.running()) {
            RowGroup group = Ui.section(screen, null);
            progress = new Row(this).icon(R.drawable.m3_save).title(getString(phase(now))).support(progressText(now));
            group.addView(progress, Ui.matchWrap());
            if (now.phase == FullBackupJob.Phase.WAITING || now.phase == FullBackupJob.Phase.INSTAGRAM) {
                Ui.note(group, getString(R.string.fb_keep_open));
            }
            Ui.mainAction(screen, getString(R.string.fb_cancel), FullBackupJob::cancel);
            return;
        }
        if (now.phase == FullBackupJob.Phase.DONE || now.phase == FullBackupJob.Phase.FAILED) {
            RowGroup group = Ui.section(screen, null);
            boolean failed = now.phase == FullBackupJob.Phase.FAILED;
            group.addView(new Row(this).icon(failed ? R.drawable.m3_block : R.drawable.m3_check)
                    .title(getString(failed ? R.string.fb_failed_title : now.kind == FullBackupJob.Kind.BACKUP
                            ? R.string.fb_saved_title : R.string.fb_restored_title))
                    .support(failed ? getString(error(now.error)) : result(now)), Ui.matchWrap());
        }
        RowGroup actions = Ui.section(screen, null);
        actions.addView(new Row(this).icon(R.drawable.m3_save).title(R.string.fb_create).support(R.string.fb_create_sub)
                .opens(this::warn), Ui.matchWrap());
        actions.addView(new Row(this).icon(R.drawable.m3_history).title(R.string.fb_restore).support(R.string.fb_restore_sub)
                .opens(() -> pick.launch(new String[]{"*/*"})), Ui.matchWrap());
        RowGroup in = Ui.section(screen, getString(R.string.fb_included));
        Ui.note(in, getString(R.string.fb_included_list));
        RowGroup out = Ui.section(screen, getString(R.string.fb_excluded));
        Ui.note(out, getString(R.string.fb_excluded_list));
    }

    // ---- texts ----

    private static int phase(FullBackupJob.State now) {
        return switch (now.phase) {
            case WAITING -> R.string.fb_phase_waiting;
            case INSTAGRAM -> R.string.fb_phase_instagram;
            case APP -> R.string.fb_phase_app;
            default -> R.string.fb_phase_checking;
        };
    }

    private String progressText(FullBackupJob.State now) {
        return now.bytes <= 0 ? getString(R.string.fb_wait) : Formatter.formatFileSize(this, now.bytes);
    }

    private static int error(FullBackupJob.Error error) {
        return switch (error) {
            case PASSWORD -> R.string.fb_error_password;
            case NEWER -> R.string.fb_error_newer;
            case NO_SPACE -> R.string.fb_error_space;
            case NO_ANSWER -> R.string.fb_error_instagram;
            case CANCELLED -> R.string.fb_error_cancelled;
            default -> R.string.fb_error_other;
        };
    }

    private String result(FullBackupJob.State now) {
        FullBackupJob.Result r = now.result;
        NumberFormat nf = NumberFormat.getIntegerInstance();
        StringBuilder text = new StringBuilder(getString(R.string.fb_result, nf.format(r.rows), nf.format(r.files)));
        if (now.kind == FullBackupJob.Kind.BACKUP) {
            text.append('\n').append(getString(R.string.fb_result_size, Formatter.formatFileSize(this, r.size)));
            if (!r.instagramExpected) text.append("\n\n").append(getString(R.string.fb_no_instagram));
            if (r.skipped > 0) text.append("\n\n").append(getString(R.string.fb_result_unavailable, nf.format(r.skipped)));
        } else {
            if (r.skipped > 0) text.append('\n').append(getString(R.string.fb_result_kept, nf.format(r.skipped)));
            if (r.instagramExpected && !r.instagram) text.append("\n\n").append(getString(R.string.fb_instagram_not_restored));
            if (r.configSkipped) text.append("\n\n").append(getString(R.string.fb_config_skipped));
            text.append("\n\n").append(getString(R.string.fb_restore_hint));
        }
        if (!r.failed.isEmpty()) text.append("\n\n").append(getString(R.string.fb_result_failed, String.join(", ", r.failed)));
        return text.toString();
    }

    // ---- backup ----

    private void warn() {
        GlassDialogs.builder(this).setTitle(R.string.fb_warning_title).setMessage(R.string.fb_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.fb_warning_ok, (d, w) -> unlockThenBackup()).show();
    }

    /** The file opens what the locked folder and the locked chats keep closed: the phone's lock is asked first. */
    @SuppressWarnings("deprecation") // the newer way needs USE_BIOMETRIC; this one needs nothing
    private void unlockThenBackup() {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        Intent ask = km == null || !km.isDeviceSecure() ? null
                : km.createConfirmDeviceCredentialIntent(getString(R.string.fb_title), getString(R.string.fb_unlock));
        if (ask == null) askPassword(true, null);
        else unlock.launch(ask);
    }

    private EditText field(LinearLayout into, int hint) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setHint(hint);
        field.setSaveEnabled(false);
        into.addView(field, Ui.matchWrap());
        return field;
    }

    private void askPassword(boolean backup, @Nullable Uri uri) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 24);
        box.setPadding(side, Ui.dp(this, 8), side, 0);
        EditText password = field(box, R.string.fb_password);
        EditText again = backup ? field(box, R.string.fb_password_again) : null;
        AlertDialog dialog = GlassDialogs.builder(this).setTitle(R.string.fb_password)
                .setMessage(backup ? R.string.fb_password_new : R.string.fb_password_open).setView(box)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (password.length() < (backup ? MIN_PASSWORD : 1)) {
                password.setError(getString(R.string.fb_password_short, MIN_PASSWORD));
                return;
            }
            char[] typed = chars(password);
            if (again != null) {
                char[] second = chars(again);
                boolean equal = Arrays.equals(typed, second);
                Arrays.fill(second, '\0');
                if (!equal) {
                    Arrays.fill(typed, '\0');
                    again.setError(getString(R.string.fb_password_differs));
                    return;
                }
                again.getText().clear();
            }
            password.getText().clear();
            dialog.dismiss();
            if (backup) {
                secret = typed;
                create.launch("InstaEclipse_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date()) + ".iebackup");
            } else begin(FullBackupJob.Kind.CHECK, uri, typed);
        }));
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private static char[] chars(EditText field) {
        char[] out = new char[field.length()];
        field.getText().getChars(0, out.length, out, 0);
        return out;
    }

    private void begin(FullBackupJob.Kind kind, Uri uri, char[] password) {
        // Not on a backup: Instagram comes to the front then, over the question.
        if (kind == FullBackupJob.Kind.CHECK) askNotifications();
        if (!FullBackupJob.begin(this, kind, uri, password)) { Arrays.fill(password, '\0'); return; }
        if (kind == FullBackupJob.Kind.BACKUP) openInstagram();
    }

    private void askNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        notify.launch(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    /** Its half can only be read and written from inside it, and Android freezes it in the background. */
    private void openInstagram() {
        String target = FullBackupJob.target(this);
        Intent launch = target == null ? null : getPackageManager().getLaunchIntentForPackage(target);
        if (launch != null) Ui.start(this, launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    // ---- restore ----

    private void askRestore(BackupFile.Info info) {
        if (confirm != null && confirm.isShowing()) return;
        String when = DateFormat.getMediumDateFormat(this).format(new Date(info.created())) + " "
                + DateFormat.getTimeFormat(this).format(new Date(info.created()));
        FullBackupJob.Result has = new FullBackupJob.Result();
        has.add(info.instagram);
        has.add(info.app);
        NumberFormat nf = NumberFormat.getIntegerInstance();
        StringBuilder text = new StringBuilder(getString(R.string.fb_restore_confirm, when, nf.format(has.rows), nf.format(has.files)));
        if (!info.hasInstagram()) text.append("\n\n").append(getString(R.string.fb_no_instagram));
        else if (FullBackupJob.target(this) == null) text.append("\n\n").append(getString(R.string.fb_instagram_missing));
        else text.append("\n\n").append(getString(R.string.fb_restore_restarts));
        confirm = GlassDialogs.builder(this).setTitle(R.string.fb_restore).setMessage(text)
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (d, w) -> FullBackupJob.reset())
                .setPositiveButton(R.string.fb_restore_ok, (d, w) -> {
                    if (FullBackupJob.confirmRestore(this) && info.hasInstagram()) openInstagram();
                }).show();
    }
}
