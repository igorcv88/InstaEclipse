package ps.reso.instaeclipse.utils.patcher;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ps.reso.instaeclipse.BuildConfig;
import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.glass.GlassDialogs;
import ps.reso.instaeclipse.ui.kit.Row;
import ps.reso.instaeclipse.ui.kit.RowGroup;
import ps.reso.instaeclipse.ui.kit.ScreenHeader;
import ps.reso.instaeclipse.ui.kit.SubScreenActivity;
import ps.reso.instaeclipse.ui.kit.Ui;
import ps.reso.instaeclipse.ui.screens.DefaultLinksActivity;
import ps.reso.instaeclipse.ui.screens.GetInstagramActivity;
import ps.reso.instaeclipse.utils.core.FilePick;
import ps.reso.instaeclipse.utils.core.IgCompat;
import ps.reso.instaeclipse.utils.ipc.CloneTrust;
import ps.reso.instaeclipse.utils.links.AppLinks;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.patcher.PatchFlow.Stage;

/**
 * Builds InstaEclipse into the Instagram file the user picks and installs the result, for phones
 * without root, in five pages: Source, Options, Patch, Install, Done. A bar at the bottom always
 * holds the page's main action and its state. Where the user is lives in {@link PatchFlow}, so a
 * rotation, a theme change or leaving the app mid-patch comes back to the same page.
 * An Instagram that can't be updated is only removed after a warning and Android's own question.
 */
public final class PatcherActivity extends SubScreenActivity {
    private static final String STATE_SOURCE_URI = "patcher_source_uri";
    private static final String STATE_SOURCE_NAME = "patcher_source_name";
    private static final String STATE_PATCHED_PATH = "patcher_patched_path";
    private static final String STATE_PATCHED_PKG = "patcher_patched_pkg";
    private static final String STATE_PATCHED_CODE = "patcher_patched_code";
    private static final String STATE_PATCHED_VERSION = "patcher_patched_version";
    private static final String STATE_FROM_PHONE = "patcher_from_phone";
    private static final String STATE_STAGE = "patcher_stage";
    /** Starts with the Instagram on this phone picked. */
    public static final String EXTRA_USE_INSTALLED = "use_installed";
    /** With {@link #EXTRA_USE_INSTALLED}: the copy to patch again, when it isn't the one that opens links. */
    public static final String EXTRA_PACKAGE = "package";
    private static final String PREFS = "instaeclipse_patcher";
    private static final String KEY_BACKED_UP = "keyBackedUp";
    /** After install: delete the work files and the patched file. */
    private static final String KEY_CLEAN = "cleanAfterInstall";
    /** After install: delete the Instagram file the user picked. Off unless the user turned it on. */
    private static final String KEY_DELETE_ORIGINAL = "deleteOriginal";
    /** The folder picked for the copy, when it goes to a folder. */
    private static final String KEY_KEEP_FOLDER = "keepFolder";
    /** Keep a copy of the patched file. */
    private static final String KEY_KEEP = "keepCopy";
    /** "downloads" or "folder". */
    private static final String KEY_KEEP_WHERE = "keepWhere";
    /** Notifications were asked for once, at the first patch. */
    private static final String KEY_ASKED_NOTIFY = "askedNotify";
    private static final String WHERE_DOWNLOADS = "downloads", WHERE_FOLDER = "folder";
    private static final Pattern VERSION = Pattern.compile("(\\d{2,4}(?:\\.\\d{1,6}){3,5})");
    private static final int[] STEP_NAMES = {R.string.patch_step_source, R.string.patch_step_options,
            R.string.patch_step_patch, R.string.patch_step_install, R.string.patch_step_done};

    private PatchFlow flow;
    private final LinearLayout[] pages = new LinearLayout[5];
    private StepIndicator indicator;
    private TextView stepTitle;

    // Source
    private Row chosenRow, earlierRow, phoneRow, fileRow;
    private MaterialButton phoneButton, pickButton;
    // Options
    private Row whatRow, cleanRow, originalRow, keepRow, whereRow, clearRow, keyRow, restoreRow;
    private MaterialButton clearButton, keyButton, restoreButton;
    private TextView beforeNote;
    // Patch
    private TextView steps;
    private PatchChecklist checklist;
    /** The open "patch this version anyway?" question, so it is asked once. */
    @Nullable private androidx.appcompat.app.AlertDialog askDialog;
    /** Runs once the notification question was answered (whatever the answer). */
    @Nullable private Runnable afterNotify;
    private Row patchProblemRow;
    // Log: a fixed button in the bottom bar opens it in a sheet
    private android.widget.ImageButton logButton;
    @Nullable private BottomSheetDialog logSheet;
    private TextView sheetLog;
    private androidx.core.widget.NestedScrollView sheetScroll;
    private MaterialButton patchProblemButton;
    // Install
    private Row readyRow, copyRow, removeNote, restoreNote, installProblemRow;
    private MaterialButton copyButton, installProblemButton;
    // Done
    private Row resultRow, doneCopyRow, spaceRow, allowRow, linksRow;
    private MaterialButton doneShareButton;
    // Bottom bar
    private LinearLayout barView, barButtons;
    private LinearProgressIndicator barProgress;
    private TextView barStatus;
    private MaterialButton backButton, nextButton;

    /** Bytes the patcher files take; -1 until read. */
    private long filesSize = -1;
    private boolean waitingForRemoval;
    /** The Instagram this patch goes onto (the copy's name when installing as a separate app); null until read. */
    @Nullable private InstalledInstagram phone;
    /** The installed Instagram "use the one on this phone" patches; the same as {@link #phone} unless making a copy. */
    @Nullable private InstalledInstagram source;
    private boolean phoneUsable;
    /** The Instagram that opens links, as last read. */
    @Nullable private String linked;
    /** This phone's patch key certificate, to tell our own copies from other apps; null when there is no key. */
    @Nullable private byte[] ourCert;
    // Install as a separate app
    private CloneOptions clone;
    /** What is wrong with the copy's name; null until checked. */
    @Nullable private CloneRename.Problem cloneProblem;
    /** A copy of ours already has the name: the install updates it. */
    private boolean cloneUpdates;
    /** The key was read once, so a copy of ours can be told from another app's. */
    private boolean keyRead;
    /** Counts the reads of the phone, so an older one that comes back late changes nothing. */
    private int phoneReads;
    private final Runnable readAfterTyping = () -> readPhone(null);
    /** A patched file from an earlier visit that isn't installed yet; null when there is none. */
    @Nullable private LeftoverPatch earlier;
    @Nullable private String keySha;
    private boolean keyBroken;
    @Nullable private char[] keyPassword;
    /** Runs once Android 9 allowed saving into Download. */
    @Nullable private Runnable afterStorage;

    private final ActivityResultLauncher<String[]> sourcePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                if (!FilePick.accepts(this, uri, FilePick.APP_EXTS)) {
                    FilePick.wrongFile(this, ".apk / .apkm / .apks / .xapk");
                    return;
                }
                // Kept readable after Android closes the app, so a stopped patch can run again.
                Uri before = flow.sourceUri;
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    if (before != null && !before.equals(uri)) {
                        getContentResolver().releasePersistableUriPermission(before, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    }
                } catch (RuntimeException ignored) { }
                flow.sourceUri = uri;
                flow.sourceName = nameOf(uri);
                flow.fromPhone = false;
                forgetPatched();
            });

    private final InstallPermission permission = new InstallPermission(this);

    private final ActivityResultLauncher<String> keySaver = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/x-pkcs12"), this::writeKey);

    private final ActivityResultLauncher<String[]> keyPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null && !FilePick.accepts(this, uri, FilePick.KEY_EXTS)) {
                    FilePick.wrongFile(this, ".p12");
                    return;
                }
                if (uri != null) askPassword(R.string.key_restore, R.string.key_password_old, 1, pw -> readKey(uri, pw));
            });

    private final ActivityResultLauncher<Uri> folderPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri != null) {
                    try {
                        getContentResolver().takePersistableUriPermission(uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    } catch (RuntimeException ignored) { }
                    prefs().edit().putString(KEY_KEEP_FOLDER, uri.toString()).putString(KEY_KEEP_WHERE, WHERE_FOLDER)
                            .putBoolean(KEY_KEEP, true).apply();
                }
                refresh();
            });

    private final ActivityResultLauncher<String> storagePermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                Runnable then = afterStorage;
                afterStorage = null;
                if (granted && then != null) then.run();
                else if (!granted) Ui.toast(this, R.string.patch_storage_denied);
            });

    private final ActivityResultLauncher<String> notifyPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                // Patching goes on either way; without it only the notification is missing.
                Runnable then = afterNotify;
                afterNotify = null;
                ModuleLog.line("[patcher] notifications " + (granted ? "allowed" : "refused"));
                if (then != null) then.run();
            });

    private final PatchFlow.Screen patching = new PatchFlow.Screen() {
        @Override public void changed() {
            refresh();
        }

        @Override public void onProgress(int percent) {
            refresh();
        }

        @Override public void onResult(@Nullable InstallProblem problem) {
            installResult(problem);
        }

        @Override public void onStep(PatchSteps.Step step, @Nullable String detail, int percent) {
            refresh();
        }

        @Override public void onSuccess(File apk, String packageName, String versionName, long versionCode,
                                        @Nullable PatchedCopy.Result copy) {
            flow.step(getString(R.string.patch_ready, versionName));
            if (copy != null) flow.step(copy.ok ? getString(R.string.patch_saved_to, copy.place)
                    : getString(R.string.patch_not_saved));
            readPhone(null);
            show(Stage.INSTALL);
        }

        @Override public void onFailure(int statusRes, String detail) {
            // The flow put the reason on the failed step and chose what to do next.
            flow.step(getString(R.string.patch_stopped));
            refresh();
            announce(getString(R.string.patch_stopped) + ". " + flow.problemText);
        }

        @Override public void onMod(String packageName, String signer) {
            flow.step(getString(R.string.patch_stopped));
            refresh();
            GlassDialogs.builder(PatcherActivity.this).setTitle(R.string.patch_mod_title)
                    .setMessage(getString(R.string.patch_mod, packageName, CloneTrust.pretty(signer)))
                    .setPositiveButton(R.string.patch_mod_ok, (d, w) -> startPatching(signer))
                    .setNegativeButton(R.string.ui_cancel, null).show();
        }

        @Override public void onCancelled() {
            flow.step(getString(R.string.patcher_status_cancelled));
            refresh();
            announce(getString(R.string.patcher_status_cancelled));
        }
    };

    @NonNull @Override protected CharSequence title() { return getString(R.string.patch_title); }

    @Override protected CharSequence note() { return getString(R.string.patch_note); }

    @Override
    protected void build(@NonNull LinearLayout screen, @Nullable Bundle state) {
        flow = PatchFlow.get(this);
        if (flow.fresh()) {
            if (state != null) restore(state);
            else if (getIntent().getBooleanExtra(EXTRA_USE_INSTALLED, false)) flow.fromPhone = true;
            if (state == null) presetClone(getIntent());
        }

        indicator = new StepIndicator(this);
        LinearLayout.LayoutParams ilp = Ui.matchWrap();
        ilp.topMargin = Ui.dp(this, 8);
        screen.addView(indicator, ilp);
        stepTitle = Ui.text(this, R.style.TextAppearance_IE_M3_AppName, "");
        stepTitle.setAccessibilityHeading(true);
        LinearLayout.LayoutParams tlp = Ui.matchWrap();
        tlp.topMargin = Ui.dp(this, 12);
        screen.addView(stepTitle, tlp);

        for (int i = 0; i < pages.length; i++) {
            pages[i] = new LinearLayout(this);
            pages[i].setOrientation(LinearLayout.VERTICAL);
            screen.addView(pages[i], Ui.matchWrap());
        }
        buildSource(pages[0]);
        buildOptions(pages[1]);
        buildPatch(pages[2]);
        buildInstall(pages[3]);
        buildDone(pages[4]);
        buildBar();

        // A run stopped by Android closing the app can't be shown: start that page again.
        if (flow.stage == Stage.PATCH && flow.worker == null && flow.steps.isEmpty()) flow.stage = Stage.OPTIONS;
        if ((flow.stage == Stage.INSTALL) && flow.patchedApk == null) flow.stage = Stage.OPTIONS;
        flow.attach(patching);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { back(); }
        });
        refresh();
        if (flow.showLog) openLog();
        // Also after Android restores this screen from its saved state, the usual case after a kill.
        askAfterKill();
    }

    /**
     * A patch was running when Android closed InstaEclipse (memory, battery saving, or a crash):
     * say so, then patch the same file again or start over.
     */
    private void askAfterKill() {
        if (PatchFlow.busy()) return;
        PatchFlow.Interrupted was = PatchFlow.interrupted(this);
        if (was == null) return;
        PatchFlow.forgetInterrupted(this);
        ModuleLog.line("[patcher] a patch was running when Android closed the app");
        if (flow.fresh() || flow.stage == Stage.OPTIONS || flow.stage == Stage.SOURCE) {
            if (was.fromPhone) {
                flow.fromPhone = true;
            } else if (was.uri != null && flow.sourceUri == null) {
                flow.sourceUri = was.uri;
                flow.sourceName = was.name;
            }
        }
        flow.logLine("Android closed InstaEclipse while it was patching");
        refresh();
        GlassDialogs.builder(this).setTitle(R.string.patch_killed_title)
                .setMessage(R.string.patch_killed_body)
                .setPositiveButton(R.string.patch_killed_again, (d, w) -> {
                    if (flow.fromPhone) {
                        readPhone(this::patchWithStorage);
                    } else if (flow.sourceUri != null && readable(flow.sourceUri)) {
                        show(Stage.OPTIONS);
                        patchWithStorage();
                    } else {
                        // The file can't be read any more: pick it again.
                        flow.sourceUri = null;
                        flow.sourceName = null;
                        show(Stage.SOURCE);
                        Ui.toast(this, R.string.patch_killed_pick);
                    }
                })
                .setNegativeButton(R.string.patch_killed_over, (d, w) -> {
                    flow.sourceUri = null;
                    flow.sourceName = null;
                    flow.fromPhone = false;
                    forgetPatched();
                    show(Stage.SOURCE);
                })
                .show();
    }

    private boolean readable(Uri uri) {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            return in != null;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (flow != null) flow.visible = true;
        PatchService.seen(this);
    }

    @Override
    protected void onStop() {
        if (flow != null) flow.visible = false;
        super.onStop();
    }

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void restore(Bundle state) {
        String uri = state.getString(STATE_SOURCE_URI);
        flow.sourceUri = uri == null ? null : Uri.parse(uri);
        flow.sourceName = state.getString(STATE_SOURCE_NAME);
        String path = state.getString(STATE_PATCHED_PATH);
        flow.patchedApk = path == null ? null : new File(path);
        if (flow.patchedApk != null && !flow.patchedApk.isFile()) flow.patchedApk = null;
        flow.patchedPackage = state.getString(STATE_PATCHED_PKG);
        flow.patchedCode = state.getLong(STATE_PATCHED_CODE);
        flow.patchedVersion = state.getString(STATE_PATCHED_VERSION);
        flow.fromPhone = state.getBoolean(STATE_FROM_PHONE);
        try {
            flow.stage = Stage.valueOf(state.getString(STATE_STAGE, Stage.SOURCE.name()));
        } catch (IllegalArgumentException e) {
            flow.stage = Stage.SOURCE;
        }
        if (flow.stage == Stage.DONE || flow.stage == Stage.PATCH) flow.stage = Stage.OPTIONS;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(STATE_SOURCE_URI, flow.sourceUri == null ? null : flow.sourceUri.toString());
        out.putString(STATE_SOURCE_NAME, flow.sourceName);
        out.putString(STATE_PATCHED_PATH, flow.patchedApk == null ? null : flow.patchedApk.getAbsolutePath());
        out.putString(STATE_PATCHED_PKG, flow.patchedPackage);
        out.putLong(STATE_PATCHED_CODE, flow.patchedCode);
        out.putString(STATE_PATCHED_VERSION, flow.patchedVersion);
        out.putBoolean(STATE_FROM_PHONE, flow.fromPhone);
        out.putString(STATE_STAGE, flow.stage.name());
    }

    @Override
    protected void onResume() {
        super.onResume();
        attachAgain();
        flow.visible = true;
        refresh();
        readFilesSize();
        boolean removed = waitingForRemoval;
        waitingForRemoval = false;
        readPhone(null);
        if (flow.installing) {
            SessionInstaller.ifUnanswered(this, () -> {
                if (isFinishing() || isDestroyed()) return;
                flow.installing = false;
                flow.step(getString(R.string.patch_not_installed));
                refresh();
            });
        }
        // The button may have been used meanwhile, so never start a second install.
        if (removed) Removal.await(this, targetPackage(), () -> {
            if (!flow.installing && !flow.installed) installPatched();
        });
    }

    /** Opened again while this screen is on top (single top): the same flow, the new wishes. */
    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        // The notification opens the screen with no wishes: keep the ones it was opened with.
        if (intent.hasExtra(EXTRA_USE_INSTALLED) || intent.hasExtra(EXTRA_PACKAGE)) setIntent(intent);
        if (flow != null && flow.fresh() && intent.getBooleanExtra(EXTRA_USE_INSTALLED, false)) flow.fromPhone = true;
        if (flow != null && flow.fresh() && intent.hasExtra(EXTRA_PACKAGE)) {
            presetClone(intent);
            if (clone != null) clone.sync();
        }
    }

    /**
     * Another screen asked to patch a package again: a copy of ours turns "install as a separate
     * app" on with its name (and its name on the home screen), any other Instagram turns it off.
     */
    private void presetClone(Intent intent) {
        String asked = intent.getStringExtra(EXTRA_PACKAGE);
        if (asked == null) return;
        android.content.SharedPreferences p = prefs();
        boolean known = ps.reso.instaeclipse.utils.core.KnownInstagrams.isKnown(this, asked)
                || asked.equals(CloneChoice.pkg(p));
        boolean ours = !InstagramSignature.PACKAGE.equals(asked)
                && (ps.reso.instaeclipse.utils.core.KnownInstagrams.clones(this).contains(asked)
                || asked.equals(CloneChoice.pkg(p)));
        switch (CloneChoice.preset(asked, known, ours)) {
            case ON:
                android.content.SharedPreferences.Editor e = p.edit().putBoolean(CloneChoice.KEY_ON, true);
                if (!asked.equals(CloneChoice.pkg(p))) {
                    e.putString(CloneChoice.KEY_PKG, asked).putString(CloneChoice.KEY_LABEL, homeLabel(asked));
                }
                e.apply();
                cloneProblem = null;
                break;
            case OFF:
                p.edit().putBoolean(CloneChoice.KEY_ON, false).apply();
                break;
            default:
                break;
        }
    }

    /** The name a copy shows on the home screen now, empty when it is Instagram's own. */
    private String homeLabel(String pkg) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            String label = String.valueOf(pm.getApplicationInfo(pkg, 0).loadLabel(pm)).trim();
            return label.equals("Instagram") ? "" : label;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /**
     * Back on top: this screen shows the flow again. Another patcher screen may have been opened on
     * top of it (Get Instagram's patch row) and ended the flow; then this one starts a fresh one.
     */
    private void attachAgain() {
        if (flow == null) return;
        if (PatchFlow.peek() != flow) {
            flow.detach(patching);
            flow = PatchFlow.get(this);
            if (flow.stage == Stage.INSTALL && flow.patchedApk == null) flow.stage = Stage.OPTIONS;
            flow.attach(patching);
            readFilesSize();
        } else if (!flow.attached(patching)) {
            flow.attach(patching);
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        layoutBar();
    }

    @Override
    protected void onDestroy() {
        if (askDialog != null) {
            // Asked again by the next screen: the flow keeps the question until it is answered.
            androidx.appcompat.app.AlertDialog d = askDialog;
            askDialog = null;
            d.dismiss();
        }
        if (logSheet != null) {
            // Gone with the screen, not closed by the user: it opens again after a rotation.
            BottomSheetDialog sheet = logSheet;
            logSheet = null;
            sheet.dismiss();
        }
        if (barView != null) barView.removeCallbacks(readAfterTyping);
        // Left for good: a later visit starts with the log closed.
        if (isFinishing()) flow.showLog = false;
        flow.detach(patching);
        // A patched file that isn't installed stays (the user was asked when leaving): the next
        // visit offers it. It goes after a good install (when the user asked for that) or on delete.
        // Only the screen that showed the flow last ends it, never a second one opened on top.
        if (isFinishing() && !PatchFlow.busy() && PatchFlow.peek() == flow) PatchFlow.end(patching);
        super.onDestroy();
    }

    /**
     * The header's back button: never leaves a running patch without asking, nor a patched file
     * that isn't installed yet.
     */
    @Override
    public void finish() {
        if (flow != null && flow.worker != null) {
            askToStop();
            return;
        }
        if (flow != null && askToLeave()) return;
        super.finish();
    }

    /** True when a dialog asks what happens to the patched file waiting to be installed. */
    private boolean askToLeave() {
        File f = flow.patchedApk;
        boolean there = f != null && f.isFile();
        if (!LeftoverPatch.askBeforeLeaving(there, flow.installed,
                flow.installing || flow.saving || flow.clearing)) {
            return false;
        }
        GlassDialogs.builder(this).setTitle(R.string.patch_leave_title)
                .setMessage(getString(R.string.patch_leave_body, Formatter.formatShortFileSize(this, f.length())))
                .setPositiveButton(R.string.patch_leave_keep, (d, w) -> {
                    LeftoverPatch left = LeftoverPatch.read(this);
                    if (left == null || !left.is(f)) {
                        LeftoverPatch.remember(this, f, flow.patchedPackage, flow.patchedVersion, flow.patchedCode);
                    }
                    super.finish();
                })
                .setNegativeButton(R.string.patch_leave_delete, (d, w) -> {
                    deletePatched(f);
                    super.finish();
                })
                .setNeutralButton(R.string.patch_leave_stay, null).show();
        return true;
    }

    /** The user chose to delete the patched file that wasn't installed. */
    private void deletePatched(File f) {
        LeftoverPatch left = LeftoverPatch.read(this);
        if (left == null || left.is(f)) LeftoverPatch.forget(this);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        if (f.equals(flow.patchedApk)) forgetPatched();
        if (earlier != null && earlier.is(f)) earlier = null;
        ModuleLog.line("[patcher] the user deleted the patched file that wasn't installed");
    }

    /** Android's back: the page before, or out of the patcher from the first and last page. */
    private void back() {
        if (flow.worker != null) {
            askToStop();
            return;
        }
        if (flow.installing || flow.clearing) return;
        switch (flow.stage) {
            case OPTIONS: show(Stage.SOURCE); break;
            case PATCH:
            case INSTALL: show(Stage.OPTIONS); break;
            default: finish();
        }
    }

    private void askToStop() {
        if (flow.stopping) return;
        GlassDialogs.builder(this).setTitle(R.string.patch_stop_title).setMessage(R.string.patch_stop_body)
                .setPositiveButton(R.string.patch_stop_ok, (d, w) -> flow.stopNow())
                .setNegativeButton(R.string.patch_keep_going, null).show();
    }

    // ------------------------------------------------------------------ pages

    private void buildSource(LinearLayout page) {
        RowGroup chosen = Ui.section(page, getString(R.string.patch_source_label));
        chosenRow = new Row(this).title(R.string.patch_source_none);
        chosen.addView(chosenRow);
        earlierRow = new Row(this).title(R.string.patch_ready_earlier);
        earlierRow.tap(this::askEarlier);
        earlierRow.button(getString(R.string.patch_install_again), true, this::useEarlier);
        earlierRow.setVisibility(View.GONE);
        chosen.addView(earlierRow);

        RowGroup pick = Ui.section(page, getString(R.string.patch_pick_label));
        phoneRow = new Row(this).title(R.string.patch_use_phone);
        phoneButton = phoneRow.button(getString(R.string.patch_use), false, () -> {
            flow.fromPhone = true;
            forgetPatched();
        });
        phoneRow.setVisibility(View.GONE);
        pick.addView(phoneRow);
        Row get = new Row(this).title(R.string.patch_pick_download).support(R.string.patch_no_file_sub);
        get.button(getString(R.string.patch_get), false,
                () -> startActivity(new Intent(this, GetInstagramActivity.class)
                        .putExtra(GetInstagramActivity.EXTRA_FROM_PATCHER, true)));
        pick.addView(get);
        fileRow = new Row(this).title(R.string.patch_pick_file).support(R.string.patch_file_none);
        pickButton = fileRow.button(getString(R.string.ui_choose), false, this::pickFile);
        pick.addView(fileRow);

        // On the first page so it can be restored before choosing a file (an update needs it).
        RowGroup keys = Ui.section(page, getString(R.string.key_section));
        keyRow = new Row(this).title(R.string.key_title);
        keyButton = keyRow.button(getString(R.string.key_back_up), false, () ->
                askPassword(R.string.key_title, R.string.key_password_new, PatchKey.MIN_PASSWORD, pw -> {
                    keyPassword = pw;
                    launch(keySaver, "InstaEclipse-key.p12");
                }));
        keys.addView(keyRow);
        restoreRow = new Row(this).title(R.string.key_restore).support(R.string.key_restore_sub);
        restoreButton = restoreRow.button(getString(R.string.ui_choose), false,
                () -> launch(keyPicker, FilePick.KEY_MIMES));
        keys.addView(restoreRow);
    }

    private void buildOptions(LinearLayout page) {
        RowGroup what = Ui.section(page, getString(R.string.patch_what));
        whatRow = new Row(this).title(R.string.patch_source_none);
        what.addView(whatRow);
        beforeNote = Ui.note(what, getString(R.string.patch_before_body));
        what.addView(new Row(this).title(R.string.links_title)
                .opens(() -> startActivity(new Intent(this, DefaultLinksActivity.class))));

        RowGroup copy = Ui.section(page, null);
        clone = new CloneOptions(copy, prefs(), this::cloneChanged);

        RowGroup after = Ui.section(page, getString(R.string.patch_after));
        cleanRow = new Row(this).title(R.string.patch_clean).support(R.string.patch_clean_sub)
                .toggle(prefs().getBoolean(KEY_CLEAN, true), on -> prefs().edit().putBoolean(KEY_CLEAN, on).apply());
        after.addView(cleanRow);
        originalRow = new Row(this).title(R.string.patch_delete_original).support(R.string.patch_delete_original_sub)
                .toggle(prefs().getBoolean(KEY_DELETE_ORIGINAL, false),
                        on -> prefs().edit().putBoolean(KEY_DELETE_ORIGINAL, on).apply());
        after.addView(originalRow);
        keepRow = new Row(this).title(R.string.patch_keep_copy).support(R.string.patch_keep_copy_any)
                .toggle(keepCopy(), on -> {
                    prefs().edit().putBoolean(KEY_KEEP, on).apply();
                    if (on && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !WHERE_FOLDER.equals(where())) {
                        withStorage(this::refresh);
                    }
                    refresh();
                });
        after.addView(keepRow);
        whereRow = new Row(this).title(R.string.patch_keep_where).opens(this::chooseWhere);
        after.addView(whereRow);
        clearRow = new Row(this).title(R.string.patch_clear_files);
        clearButton = clearRow.button(getString(R.string.patch_clear), false, this::clearFiles);
        after.addView(clearRow);

    }

    private void buildPatch(LinearLayout page) {
        RowGroup progress = Ui.section(page, getString(R.string.patch_progress));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        box.setPadding(p, p, p, p);
        steps = Ui.text(this, R.style.TextAppearance_IE_M3_Note, "");
        box.addView(steps, Ui.matchWrap());
        progress.addView(box, Ui.matchWrap());
        checklist = new PatchChecklist(this);
        checklist.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        progress.addView(checklist, Ui.matchWrap());
        patchProblemRow = new Row(this);
        patchProblemRow.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        patchProblemButton = patchProblemRow.button("", true, () -> { });
        patchProblemRow.setVisibility(View.GONE);
        progress.addView(patchProblemRow);

    }

    private void buildInstall(LinearLayout page) {
        RowGroup ready = Ui.section(page, null);
        readyRow = new Row(this).title("");
        ready.addView(readyRow);
        copyRow = new Row(this).title(R.string.patch_save_copy);
        copyRow.tap(this::openCopyFolder);
        copyButton = copyRow.button(getString(R.string.patch_save), false, this::copyButton);
        ready.addView(copyRow);
        installProblemRow = new Row(this);
        installProblemRow.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        installProblemButton = installProblemRow.button("", true, () -> { });
        installProblemRow.setVisibility(View.GONE);
        ready.addView(installProblemRow);

        RowGroup notes = Ui.section(page, getString(R.string.patch_install_notes));
        removeNote = new Row(this).title(R.string.patch_note_update_title).support(R.string.patch_note_update);
        notes.addView(removeNote);
        restoreNote = new Row(this).title(R.string.patch_note_restore_title).support(R.string.patch_note_restore);
        notes.addView(restoreNote);
        notes.addView(new Row(this).title(R.string.patch_note_protect_title).support(R.string.patch_note_protect));
    }

    private void buildDone(LinearLayout page) {
        RowGroup result = Ui.section(page, null);
        resultRow = new Row(this).title(R.string.patch_installed);
        resultRow.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        result.addView(resultRow);
        // Where the features are once Instagram is open (the Search tab hold, see UIHookManager).
        result.addView(new Row(this).icon(R.drawable.m3_menu).title(R.string.patch_done_menu)
                .support(R.string.patch_done_menu_sub));
        doneCopyRow = new Row(this).title(R.string.patch_copy_label);
        doneCopyRow.tap(this::openCopyFolder);
        doneShareButton = doneCopyRow.button(getString(R.string.patch_share), false, this::shareCopy);
        result.addView(doneCopyRow);
        spaceRow = new Row(this).title(R.string.patch_space);
        result.addView(spaceRow);
        allowRow = new Row(this).title(R.string.patch_allow).support(R.string.patch_allow_sub);
        allowRow.button(getString(R.string.patch_allow_button), true, this::allow);
        result.addView(allowRow);
        // A separate app can't be verified for instagram.com, so Android sends links to the
        // official app until the user turns on "Open supported links" for the copy.
        linksRow = new Row(this).title(R.string.patch_clone_links).support(R.string.patch_clone_links_sub);
        linksRow.button(getString(R.string.patch_clone_links_button), false, this::openLinkSettings);
        result.addView(linksRow);
    }

    /** Android's "Open by default" page of the copy, where its links are turned on. */
    private void openLinkSettings() {
        String pkg = flow.patchedPackage;
        if (pkg == null || android.os.Build.VERSION.SDK_INT < 31) return;
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                    Uri.parse("package:" + pkg)));
        } catch (Throwable t) {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + pkg)));
        }
    }

    /** The bar at the bottom: state, then Back and the page's main action. Always in reach. */
    private void buildBar() {
        barView = new LinearLayout(this);
        barView.setOrientation(LinearLayout.VERTICAL);
        barView.setClickable(true);
        int surface = MaterialColors.getColor(barView, com.google.android.material.R.attr.colorSurfaceContainer);
        int hair = MaterialColors.getColor(barView, com.google.android.material.R.attr.colorOutlineVariant);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(surface);
        float r = Ui.dp(this, 28);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(Math.max(1, Ui.dp(this, 1) / 2), hair);
        barView.setBackground(bg);
        barView.setElevation(Ui.dp(this, 2));

        barProgress = new LinearProgressIndicator(this);
        barProgress.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams plp = Ui.matchWrap();
        plp.leftMargin = plp.rightMargin = Ui.dp(this, 28);
        plp.topMargin = Ui.dp(this, 10);
        barView.addView(barProgress, plp);

        barStatus = Ui.text(this, R.style.TextAppearance_IE_M3_Support, "");
        barStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        barStatus.setGravity(Gravity.CENTER_HORIZONTAL);
        barStatus.setMaxLines(2);
        barStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);

        barButtons = new LinearLayout(this);
        // Labels wrap or shrink to show whole at any font size and in every language.
        backButton = FitButton.of(this, getString(R.string.ui_back), false, this::barBack);
        nextButton = FitButton.of(this, "", true, this::barNext);
        // Large fonts: both buttons keep room for two lines, so the bar never jumps between pages.
        boolean big = getResources().getConfiguration().fontScale >= 1.3f;
        for (MaterialButton b : new MaterialButton[]{backButton, nextButton}) {
            b.setMinHeight(Ui.dp(this, 52));
            if (big) b.setMinLines(2);
        }
        // The log has a fixed place here, so a growing page never pushes it out of reach.
        logButton = ScreenHeader.iconButton(this, R.drawable.m3_log, R.string.patch_log, this::openLog);
        layoutBar();

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        overlay().addView(barView, lp);
        // The page scrolls up from under the bar, so its last row is never hidden.
        barView.addOnLayoutChangeListener((v, l, t, rr, b, ol, ot, or, ob) -> {
            int h = b - t + Ui.dp(this, 16);
            if (scroller().getPaddingBottom() != h) {
                scroller().setPadding(scroller().getPaddingLeft(), scroller().getPaddingTop(),
                        scroller().getPaddingRight(), h);
            }
        });
    }

    /** Wide screens (landscape, tablets) put the state beside the buttons, phones above them. */
    private void layoutBar() {
        if (barView == null) return;
        Configuration c = getResources().getConfiguration();
        // Landscape keeps the bar to one row, so the page keeps most of the low screen.
        boolean wide = c.screenWidthDp >= 560 && (c.fontScale < 1.5f || c.screenHeightDp < 480);
        barView.removeView(barStatus);
        barView.removeView(barButtons);
        barButtons.removeAllViews();
        barButtons.setOrientation(LinearLayout.HORIZONTAL);
        barButtons.setGravity(Gravity.CENTER_VERTICAL);
        int side = Ui.dp(this, 16), gap = Ui.dp(this, 12);
        barButtons.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 12));
        if (wide) {
            barStatus.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            barButtons.addView(barStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams log = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48));
            log.setMarginStart(gap);
            barButtons.addView(logButton, log);
            LinearLayout.LayoutParams back = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            back.setMarginStart(gap);
            barButtons.addView(backButton, back);
            LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(Ui.dp(this, 200),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            next.setMarginStart(gap);
            barButtons.addView(nextButton, next);
            barView.addView(barButtons, Ui.matchWrap());
        } else {
            barStatus.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams slp = Ui.matchWrap();
            slp.leftMargin = slp.rightMargin = side;
            slp.topMargin = Ui.dp(this, 6);
            barView.addView(barStatus, slp);
            LinearLayout.LayoutParams log = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48));
            log.setMarginEnd(Ui.dp(this, 4));
            barButtons.addView(logButton, log);
            barButtons.addView(backButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            next.setMarginStart(gap);
            barButtons.addView(nextButton, next);
            barView.addView(barButtons, Ui.matchWrap());
        }
    }

    /** Moves to a page and starts it at the top. */
    private void show(Stage stage) {
        boolean moved = flow.stage != stage;
        flow.stage = stage;
        refresh();
        if (moved) {
            scroller().scrollTo(0, 0);
            stepTitle.post(() -> stepTitle.sendAccessibilityEvent(
                    android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED));
        }
    }

    private void barBack() {
        if (flow.stage == Stage.DONE) {
            // Start over with a clean page; the choices stay in the settings.
            PatchFlow.end(patching);
            flow.detach(patching);
            flow = PatchFlow.get(this);
            flow.attach(patching);
            readPhone(null);
            readFilesSize();
            show(Stage.SOURCE);
            return;
        }
        back();
    }

    private void barNext() {
        if (flow.clearing || flow.saving) return;
        switch (flow.stage) {
            case SOURCE:
                if (hasSource()) show(Stage.OPTIONS);
                break;
            case OPTIONS:
                if (cloneBad(true)) {
                    refresh();
                    return;
                }
                patchWithStorage();
                break;
            case PATCH:
                if (flow.worker != null) askToStop();
                else if (flow.patchedApk != null) show(Stage.INSTALL);
                else patchWithStorage();
                break;
            case INSTALL:
                if (!flow.installing) installPatched();
                break;
            case DONE:
                Intent launch = flow.patchedPackage == null ? null
                        : getPackageManager().getLaunchIntentForPackage(flow.patchedPackage);
                if (launch != null) Ui.start(this, launch);
                break;
        }
    }

    private boolean hasSource() {
        return flow.sourceUri != null || flow.fromPhone && source != null;
    }

    // ------------------------------------------------------------------ install as a separate app

    private boolean cloneOn() {
        return CloneChoice.on(prefs());
    }

    /**
     * The one package the whole flow works on: checks of what is installed, removal, install
     * problems, the version and key notes and the Done page. While "install as a separate app" is
     * on it is the copy's name, never the official Instagram.
     */
    private String targetPackage() {
        android.content.SharedPreferences p = prefs();
        return CloneChoice.targetPackage(CloneChoice.on(p), CloneChoice.pkg(p), flow.patchedPackage,
                requestedPackage(), linked);
    }

    /** The package another screen asked to patch again, when it is an Instagram we know. */
    @Nullable
    private String requestedPackage() {
        String asked = getIntent().getStringExtra(EXTRA_PACKAGE);
        return asked != null && (ps.reso.instaeclipse.utils.core.CommonUtils.SUPPORTED_PACKAGES.contains(asked)
                || ps.reso.instaeclipse.utils.core.KnownInstagrams.isKnown(this, asked)) ? asked : null;
    }

    /** The switch or a field changed: check the name again, and drop a file patched for another name. */
    private void cloneChanged() {
        checkClone();
        if (flow.worker == null && !flow.installing && CloneChoice.stale(flow.patchedPackage, targetPackage())) {
            forgetPatched();
        }
        // Typing: read the phone once the user paused.
        barView.removeCallbacks(readAfterTyping);
        barView.postDelayed(readAfterTyping, 400);
        refresh();
    }

    /** Checks the copy's name now (the package manager answers at once). */
    private void checkClone() {
        String pkg = CloneChoice.pkg(prefs());
        CloneRename.Problem p = CloneRename.checkName(pkg);
        if (p == CloneRename.Problem.NONE) {
            p = CloneRename.checkOnPhone(this, pkg, ourCert == null ? new byte[0] : ourCert);
        }
        // Until the key was read every copy of ours would look like another app's: say nothing yet.
        cloneProblem = p == CloneRename.Problem.TAKEN && !keyRead ? null : p;
        cloneUpdates = p == CloneRename.Problem.NONE && installed(pkg);
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** True while the switch is on and the name can't be used. @param again check it once more first */
    private boolean cloneBad(boolean again) {
        if (!cloneOn()) return false;
        if (again || cloneProblem == null) checkClone();
        return cloneProblem != CloneRename.Problem.NONE;
    }

    // ------------------------------------------------------------------ the copy

    private boolean keepCopy() {
        android.content.SharedPreferences p = prefs();
        // Before the Download option, a picked folder was the only way to keep a copy.
        return p.contains(KEY_KEEP) ? p.getBoolean(KEY_KEEP, false) : p.getString(KEY_KEEP_FOLDER, null) != null;
    }

    private String where() {
        android.content.SharedPreferences p = prefs();
        String w = p.getString(KEY_KEEP_WHERE, null);
        if (w == null) w = p.getString(KEY_KEEP_FOLDER, null) != null ? WHERE_FOLDER : WHERE_DOWNLOADS;
        if (WHERE_FOLDER.equals(w) && savedFolder() == null) w = WHERE_DOWNLOADS;
        return w;
    }

    /** The folder chosen on an earlier run, while Android still lets us write there. */
    @Nullable
    private Uri savedFolder() {
        String saved = prefs().getString(KEY_KEEP_FOLDER, null);
        if (saved == null) return null;
        Uri uri = Uri.parse(saved);
        for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions()) {
            if (p.getUri().equals(uri) && p.isWritePermission()) return uri;
        }
        prefs().edit().remove(KEY_KEEP_FOLDER).apply();
        return null;
    }

    @Nullable
    private PatchedCopy.Target copyTarget() {
        if (!keepCopy()) return null;
        return target();
    }

    private PatchedCopy.Target target() {
        return WHERE_FOLDER.equals(where())
                ? new PatchedCopy.Target(PatchedCopy.Where.FOLDER, savedFolder())
                : new PatchedCopy.Target(PatchedCopy.Where.DOWNLOADS, null);
    }

    private String whereText() {
        if (WHERE_FOLDER.equals(where())) {
            String name = folderName(savedFolder());
            if (name != null) return name;
        }
        return PatchedCopy.RELATIVE_PATH;
    }

    private void chooseWhere() {
        CharSequence[] items = {getString(R.string.patch_where_downloads, PatchedCopy.RELATIVE_PATH),
                getString(R.string.patch_where_choose)};
        GlassDialogs.builder(this).setTitle(R.string.patch_keep_where)
                .setSingleChoiceItems(items, WHERE_FOLDER.equals(where()) ? 1 : 0, (d, which) -> {
                    d.dismiss();
                    if (which == 0) {
                        prefs().edit().putString(KEY_KEEP_WHERE, WHERE_DOWNLOADS).putBoolean(KEY_KEEP, true).apply();
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) withStorage(this::refresh);
                        refresh();
                    } else {
                        launch(folderPicker, null);
                    }
                })
                .setNegativeButton(R.string.ui_cancel, null).show();
    }

    /** Android 9 asks before an app writes into Download; say why first. */
    private void withStorage(Runnable then) {
        if (!PatchedCopy.needsPermission(this)) {
            then.run();
            return;
        }
        GlassDialogs.builder(this).setTitle(R.string.patch_storage_title).setMessage(R.string.patch_storage_why)
                .setPositiveButton(R.string.patch_storage_ok, (d, w) -> {
                    afterStorage = then;
                    launch(storagePermission, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
                })
                .setNegativeButton(R.string.ui_cancel, null).show();
    }

    private void patchWithStorage() {
        // A key that can't be read would fail at the end: say it before the long part.
        if (keyBroken) {
            GlassDialogs.builder(this).setTitle(R.string.patch_key_broken_title).setMessage(R.string.patch_err_key)
                    .setPositiveButton(R.string.key_restore, (d, w) -> launch(keyPicker, FilePick.KEY_MIMES))
                    .setNegativeButton(R.string.ui_cancel, null).show();
            return;
        }
        PatchedCopy.Target t = copyTarget();
        if (t != null && t.where == PatchedCopy.Where.DOWNLOADS && PatchedCopy.needsPermission(this)) {
            withStorage(() -> withNotifications(() -> startPatching(null)));
        } else {
            withNotifications(() -> startPatching(null));
        }
    }

    /** The first patch asks once for notifications (progress and "ready to install"); a no changes nothing. */
    private void withNotifications(Runnable then) {
        if (Build.VERSION.SDK_INT < 33 || prefs().getBoolean(KEY_ASKED_NOTIFY, false)
                || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            then.run();
            return;
        }
        prefs().edit().putBoolean(KEY_ASKED_NOTIFY, true).apply();
        afterNotify = then;
        try {
            notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
        } catch (RuntimeException e) {
            afterNotify = null;
            then.run();
        }
    }

    /** Saves a copy now: the one made while patching failed or none was asked for. */
    private void copyButton() {
        PatchedCopy.Result c = flow.copy;
        if (c != null && c.ok) {
            shareCopy();
            return;
        }
        PatchedCopy.Target t = target();
        if (t.where == PatchedCopy.Where.DOWNLOADS && PatchedCopy.needsPermission(this)) withStorage(this::saveNow);
        else saveNow();
    }

    private void saveNow() {
        File from = flow.patchedApk;
        if (from == null || flow.saving) return;
        PatchedCopy.Target t = target();
        String name = PatchedCopy.nameFor(from, flow.fromPhone ? null : flow.sourceName);
        flow.saving = true;
        refresh();
        android.content.Context app = getApplicationContext();
        PatchFlow f = flow;
        new Thread(() -> {
            PatchedCopy.Result r;
            try {
                r = PatchedCopy.save(app, from, name, t, () -> false);
            } catch (RuntimeException e) {
                r = PatchedCopy.Result.failed(t.where, String.valueOf(e.getMessage()));
            }
            PatchedCopy.Result done = r;
            runOnUiThread(() -> {
                f.saving = false;
                f.copy = done;
                f.step(done.ok ? getString(R.string.patch_saved_to, done.place)
                        : getString(R.string.patch_save_failed, done.error));
                f.changed();
            });
        }, "ie-patch-save").start();
    }

    private void shareCopy() {
        PatchedCopy.Result c = flow.copy;
        if (c == null || !c.ok || c.uri == null || !"content".equals(c.uri.getScheme())) {
            openCopyFolder();
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, c.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Ui.start(this, Intent.createChooser(send, getString(R.string.patch_share)));
    }

    /** Opens the folder the copy is in (the picked one or Download/InstaEclipse), else the Downloads list. */
    private void openCopyFolder() {
        PatchedCopy.Result c = flow.copy;
        if (c == null || !c.ok) return;
        try {
            Intent open = new Intent(Intent.ACTION_VIEW);
            if (c.folder != null) {
                Uri doc = android.provider.DocumentsContract.buildDocumentUriUsingTree(c.folder,
                        android.provider.DocumentsContract.getTreeDocumentId(c.folder));
                open.setDataAndType(doc, android.provider.DocumentsContract.Document.MIME_TYPE_DIR)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                // Not ours to grant: the Files app reads the phone's storage itself.
                open.setDataAndType(PatchedCopy.downloadsFolderDocument(),
                        android.provider.DocumentsContract.Document.MIME_TYPE_DIR);
            }
            if (folderViewOffForTest()) throw new android.content.ActivityNotFoundException("debug.ie.nofolderview");
            startActivity(open);
            return;
        } catch (RuntimeException e) {
            // No app shows folders that way: the Downloads list is the next best.
            ModuleLog.error("[patcher] could not open the copy's folder", e);
        }
        Ui.start(this, new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Test builds only: "adb shell setprop debug.ie.nofolderview 1" acts as if no app opens folders. */
    private static boolean folderViewOffForTest() {
        if (!ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) return false;
        try {
            return "1".equals(Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "debug.ie.nofolderview"));
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ reading the phone

    /** Reads the installed Instagram and the signing key off the main thread, then redraws. */
    private void readPhone(@Nullable Runnable then) {
        android.content.Context app = getApplicationContext();
        String patched = flow.patchedPackage;
        String requested = requestedPackage();
        boolean cloneOn = cloneOn();
        String clonePkg = CloneChoice.pkg(prefs());
        int read = ++phoneReads;
        new Thread(() -> {
            String links = AppLinks.instagram(app);
            String pkg = CloneChoice.targetPackage(cloneOn, clonePkg, patched, requested, links);
            InstalledInstagram ig = InstalledInstagram.read(app, pkg);
            String from = CloneChoice.sourcePackage(cloneOn, pkg, requested, links);
            InstalledInstagram src = from.equals(pkg) ? ig : InstalledInstagram.read(app, from);
            boolean usable = InstalledInstagram.usable(app, src);
            String sha = null;
            byte[] cert = null;
            boolean broken = false;
            try {
                PatchKey key = PatchKey.load(InstalledInstagram.keyDir(app));
                if (key != null) {
                    sha = key.sha256();
                    cert = key.certificate.getEncoded();
                }
            } catch (IOException | java.security.cert.CertificateEncodingException e) {
                broken = true;
            }
            String mine = sha;
            byte[] mineCert = cert;
            boolean bad = broken;
            // A first copy gets a free name: not used by another app, not one made here before.
            String suggestion = cloneOn && clonePkg.isEmpty() ? CloneRename.suggest(n ->
                    ps.reso.instaeclipse.utils.core.KnownInstagrams.isKnown(app, n)
                            || CloneRename.checkOnPhone(app, n, mineCert == null ? new byte[0] : mineCert)
                            == CloneRename.Problem.TAKEN) : null;
            LeftoverPatch left = LeftoverPatch.read(app);
            LeftoverPatch.Offer offer = judgeLeftover(app, left, ig);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                // A newer read is on its way with the latest choices.
                if (read != phoneReads && then == null) return;
                phone = ig;
                source = src;
                linked = links;
                phoneUsable = usable;
                keySha = mine;
                ourCert = mineCert;
                keyRead = true;
                keyBroken = bad;
                if (clone != null && suggestion != null) {
                    clone.suggest(suggestion);
                    // The target was read for no name yet: read it again for the suggested one.
                    if (then == null && !CloneChoice.pkg(prefs()).equals(pkg)) readPhone(null);
                }
                if (cloneOn()) checkClone();
                // While making a copy, only a file patched for the copy's name is offered.
                leftover(left, cloneOn && left != null && !left.pkg.equals(pkg) ? LeftoverPatch.Offer.NONE : offer);
                if (flow.fromPhone && !usable && flow.worker == null) flow.fromPhone = false;
                refresh();
                if (then != null) then.run();
            });
        }, "ie-patch-phone").start();
    }

    /** Whether the patched file kept from earlier is still to be installed. Off the main thread. */
    private static LeftoverPatch.Offer judgeLeftover(android.content.Context app, @Nullable LeftoverPatch left,
                                                     InstalledInstagram read) {
        if (left == null) return LeftoverPatch.Offer.NONE;
        boolean there = left.file.isFile();
        if (!there) return LeftoverPatch.Offer.NONE;
        InstalledInstagram ig = left.pkg.equals(read.pkg) ? read : InstalledInstagram.read(app, left.pkg);
        long at = 0;
        try {
            at = app.getPackageManager().getPackageInfo(left.pkg, 0).lastUpdateTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        return LeftoverPatch.judge(left, true, ig.versionCode, ig.patched(), at);
    }

    private void leftover(@Nullable LeftoverPatch left, LeftoverPatch.Offer offer) {
        if (offer == LeftoverPatch.Offer.INSTALLED && left != null) {
            // Installed while the app was closed: clean up as after any install.
            LeftoverPatch.forget(this);
            boolean ours = left.is(flow.patchedApk);
            if (!ours && prefs().getBoolean(KEY_CLEAN, true)) {
                //noinspection ResultOfMethodCallIgnored
                left.file.delete();
                readFilesSize();
            }
            ModuleLog.line("[patcher] the patched file from earlier was installed meanwhile");
            earlier = null;
            return;
        }
        earlier = offer == LeftoverPatch.Offer.OFFER ? left : null;
    }

    /** The earlier patched file: install it or delete it. */
    private void askEarlier() {
        LeftoverPatch e = earlier;
        if (e == null || !e.file.isFile()) {
            earlier = null;
            refresh();
            return;
        }
        GlassDialogs.builder(this).setTitle(R.string.patch_earlier_title)
                .setMessage(getString(R.string.patch_earlier_body,
                        e.version == null ? "" : e.version, Formatter.formatShortFileSize(this, e.file.length())))
                .setPositiveButton(R.string.patch_install_again, (d, w) -> useEarlier())
                .setNegativeButton(R.string.patch_leave_delete, (d, w) -> {
                    if (flow.installing || flow.worker != null) return;
                    deletePatched(e.file);
                    ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, getString(R.string.patch_earlier_deleted),
                            android.widget.Toast.LENGTH_SHORT).show();
                    readFilesSize();
                    refresh();
                })
                .setNeutralButton(R.string.ui_cancel, null).show();
    }

    /** Goes to the Install page with the patched file from earlier. */
    private void useEarlier() {
        LeftoverPatch e = earlier;
        if (e == null || !e.file.isFile() || flow.worker != null || flow.installing) {
            earlier = null;
            refresh();
            return;
        }
        if (!e.is(flow.patchedApk)) {
            flow.patchedApk = e.file;
            flow.patchedPackage = e.pkg;
            flow.patchedVersion = e.version;
            flow.patchedCode = e.code;
            flow.copy = null;
            flow.installed = false;
            flow.installFailed = false;
            flow.noProblem();
            flow.say(getString(R.string.patch_ready_earlier));
        }
        ModuleLog.line("[patcher] using the patched file from earlier: " + e.pkg + " " + e.version);
        readPhone(null);
        show(Stage.INSTALL);
    }

    private void forgetPatched() {
        flow.patchedApk = null;
        flow.patchedPackage = null;
        flow.patchedVersion = null;
        flow.copy = null;
        flow.installed = false;
        flow.noProblem();
        flow.say(null);
        refresh();
    }

    private void pickFile() {
        launch(sourcePicker, FilePick.APP_MIMES);
    }

    private <T> void launch(ActivityResultLauncher<T> launcher, T input) {
        try {
            launcher.launch(input);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(this, R.string.ig_toast_no_app_to_open);
        }
    }

    // ------------------------------------------------------------------ patching and installing

    /** @param allowed signer of a mod the user accepted after the warning, else null */
    private void startPatching(@Nullable String allowed) {
        if (flow.worker != null || flow.clearing || isFinishing() || !hasSource()) return;
        if (cloneBad(true)) {
            show(Stage.OPTIONS);
            return;
        }
        flow.patchedApk = null;
        flow.patchedPackage = null;
        flow.copy = null;
        flow.installed = false;
        flow.installFailed = false;
        flow.freed = -1;
        flow.originalKept = false;
        flow.percent = -1;
        flow.noProblem();
        flow.log.clear();
        flow.say(null);
        // Patching again after the "made by someone else" question: the version was answered already.
        PatchVersion.Check answered = allowed != null ? flow.versionYes : null;
        ApkPatchWorker worker = new ApkPatchWorker(this, flow).allow(allowed).allowVersion(answered);
        PatchedCopy.Target copy = copyTarget();
        boolean phoneSource = flow.fromPhone && source != null;
        String what = phoneSource ? source.pkg + " " + source.version + " (from the phone)" : flow.sourceName;
        List<String> header = new ArrayList<>(PatchReport.header(this, what, phone));
        if (cloneOn()) {
            // The name was checked before Next; the worker renames the file to it before patching.
            String label = CloneChoice.label(prefs());
            worker.cloneAs(CloneChoice.pkg(prefs()), label);
            header.add("Install as a separate app: " + CloneChoice.pkg(prefs())
                    + (label.isEmpty() ? "" : " (" + label + ")"));
        }
        flow.begin(worker, phoneSource || flow.sourceName != null
                && PatchTargetValidator.isBundleFileName(flow.sourceName), copy != null, header);
        flow.step(getString(R.string.patch_check_copy));
        show(Stage.PATCH);
        announce(getString(R.string.patch_started));
        if (phoneSource) worker.startInstalled(source.pkg, source.version, copy);
        else worker.start(flow.sourceUri, flow.sourceName, copy);
    }

    private void installPatched() {
        if (flow.patchedApk == null || !flow.patchedApk.isFile()) {
            flow.patchedApk = null;
            flow.step(getString(R.string.patcher_err_no_output));
            show(Stage.OPTIONS);
            return;
        }
        if (CloneChoice.stale(flow.patchedPackage, targetPackage())) {
            // Patched for another name than the one chosen now: patch again.
            forgetPatched();
            show(Stage.OPTIONS);
            return;
        }
        flow.noProblem();
        refresh();
        permission.then(this::checkAndInstall);
    }

    private void checkAndInstall() {
        // Read again: the user may have changed something since the screen opened.
        readPhone(() -> {
            if (cloneBad(true)) {
                show(Stage.OPTIONS);
                return;
            }
            InstalledInstagram.Fit fit = phone.fit(flow.patchedCode);
            if (fit == InstalledInstagram.Fit.OK) install();
            else askToRemove(removeReason());
        });
    }

    private int removeReason() {
        return phone != null && phone.fit(flow.patchedCode) == InstalledInstagram.Fit.NEWER ? R.string.get_remove_newer
                : phone != null && phone.maker == InstalledInstagram.Maker.META ? R.string.patch_remove_body
                : R.string.patch_remove_other;
    }

    /** Android won't replace it, and only the user may remove it: here first, then Android asks again. */
    private void askToRemove(int why) {
        String pkg = targetPackage();
        // A separate copy never removes the official Instagram, nor an app we can't see: Android hides
        // most apps from us, so a name that looked free may belong to one. Only our own earlier copy
        // (installed by us, so visible) may be removed.
        if (cloneOn() && !mayRemoveClone(pkg)) {
            problem(R.string.patch_clone, getString(R.string.patch_clone_err_taken), InstallProblem.Next.NONE);
            ModuleLog.line("[patcher] separate app: not removing " + pkg + ", the name is taken");
            show(Stage.OPTIONS);
            return;
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder b = GlassDialogs.builder(this)
                .setTitle(R.string.get_remove_title).setMessage(why)
                .setPositiveButton(R.string.get_remove, (d, w) -> {
                    waitingForRemoval = true;
                    Ui.start(this, new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg)));
                })
                .setNegativeButton(R.string.ui_cancel, null);
        if (why == R.string.patch_remove_other) {
            b.setNeutralButton(R.string.key_restore, (d, w) -> launch(keyPicker, FilePick.KEY_MIMES));
        }
        b.show();
    }

    private void install() {
        if (flow.patchedApk == null || flow.installing) return;
        flow.installing = true;
        flow.percent = -1;
        flow.wasPatched = phone != null && phone.patched();
        flow.step(getString(R.string.patch_installing_now));
        refresh();
        File source = flow.patchedApk;
        File parts = new File(getCacheDir(), "patcher-install");
        new Thread(() -> {
            try {
                if (SessionInstaller.install(this, unpack(source, parts), flow)) {
                    runOnUiThread(() -> {
                        if (flow.installing) {
                            flow.step(getString(R.string.patch_confirm));
                            refresh();
                        }
                    });
                }
            } catch (Throwable e) {
                // The real reason: space, memory, or Android's own words (not "no space" for all).
                ModuleLog.error("[patcher] could not hand the patched Instagram to Android", e);
                InstallProblem problem = InstallProblem.ofHandOver(e);
                flow.logLine("Install hand-over failed: " + problem.kind + " | " + problem.detail);
                flow.onResult(problem);
            }
            InstagramFile.clear(parts);
        }, "ie-patch-install").start();
    }

    /** A patched bundle is installed as its parts; a single apk as it is. */
    private static List<File> unpack(File patched, File parts) throws IOException {
        if (!PatchTargetValidator.isBundleFileName(patched.getName())) return Collections.singletonList(patched);
        InstagramFile.clear(parts);
        if (!parts.isDirectory() && !parts.mkdirs()) throw new IOException("no work folder");
        List<File> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        List<String> entries = PatchInputInspector.bundleApkEntries(PatchInputInspector.entryNames(patched));
        String base = PatchInputInspector.pickBaseEntry(entries);
        for (String entry : InstagramFile.entriesFor(entries, base, android.os.Build.SUPPORTED_ABIS)) {
            File part = new File(parts, PatchInputInspector.stagedPatcherFileName(entry, entry.equals(base), used));
            PatchInputInspector.extractEntry(patched, entry, part);
            out.add(part);
        }
        return out;
    }

    private void installResult(@Nullable InstallProblem problem) {
        if (isFinishing() || isDestroyed()) return;
        flow.installing = false;
        flow.installed = problem == null;
        flow.installFailed = problem != null;
        if (problem == null) {
            // Installed: nothing left to offer next time.
            LeftoverPatch.forget(this);
            earlier = null;
            rememberClone();
            String done = getString(flow.wasPatched ? R.string.patch_updated : R.string.patch_installed);
            flow.step(done);
            show(Stage.DONE);
            announce(done);
            afterInstall();
        } else {
            flow.step(getString(R.string.patch_not_installed));
            if (cloneOn() && problem.kind.next == InstallProblem.Next.REMOVE_OLD
                    && !mayRemoveClone(targetPackage())) {
                // Another app (hidden from us) already has this name: pick another one, remove nothing.
                problem(R.string.patch_not_installed, getString(R.string.patch_clone_err_taken),
                        InstallProblem.Next.NONE);
            } else problem(R.string.patch_not_installed, problem.text(this), problem.kind.next);
            announce(getString(R.string.patch_not_installed));
        }
        readPhone(() -> {
            // Only this phone has the key it is signed with, so there is nothing to ask.
            if (flow.installed && phone.maker == InstalledInstagram.Maker.THIS_PHONE
                    && CloneTrust.trust(this, phone.pkg)) refresh();
        });
        refresh();
    }

    /** Our own earlier copy under this name, installed by us and still visible: the only one we may remove. */
    private boolean mayRemoveClone(String pkg) {
        if (pkg == null || InstagramSignature.PACKAGE.equals(pkg)) return false;
        if (!ps.reso.instaeclipse.utils.core.KnownInstagrams.clones(this).contains(pkg)) return false;
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** A copy under its own name was installed: patching a newer Instagram later updates the same one. */
    private void rememberClone() {
        String pkg = flow.patchedPackage;
        if (!cloneOn() || pkg == null || !pkg.equals(CloneChoice.pkg(prefs()))) return;
        String label = CloneChoice.label(prefs());
        ps.reso.instaeclipse.utils.core.KnownInstagrams.remember(this, pkg, label);
        prefs().edit().putString(CloneChoice.KEY_PKG, pkg).putString(CloneChoice.KEY_LABEL, label).apply();
        ModuleLog.line("[patcher] installed as a separate app: " + pkg);
    }

    /** What went wrong, and one button for what to do about it. */
    private void problem(int title, String text, InstallProblem.Next next) {
        flow.problemTitle = title;
        flow.problemText = text;
        flow.problemNext = next;
        refresh();
    }

    private void showProblem(Row row, MaterialButton button, boolean here) {
        boolean has = here && flow.problemTitle != 0 && flow.problemText != null;
        row.setVisibility(has ? View.VISIBLE : View.GONE);
        if (!has) return;
        // On the Patch page the reason is on the failed step already.
        row.title(flow.problemTitle).support(row == patchProblemRow && flow.checks.failed() != null
                ? null : flow.problemText);
        InstallProblem.Next next = flow.problemNext == null ? InstallProblem.Next.NONE : flow.problemNext;
        button.setVisibility(next == InstallProblem.Next.NONE || next == InstallProblem.Next.TRY_AGAIN
                ? View.GONE : View.VISIBLE);
        switch (next) {
            case REMOVE_OLD:
                if (cloneOn() && !mayRemoveClone(targetPackage())) {
                    button.setVisibility(View.GONE);
                    break;
                }
                button.setText(R.string.get_remove);
                button.setOnClickListener(v -> askToRemove(removeReason()));
                break;
            case OTHER_FILE:
                button.setText(R.string.patch_next_file);
                button.setOnClickListener(v -> {
                    show(Stage.SOURCE);
                    pickFile();
                });
                break;
            case RESTORE_KEY:
                button.setText(R.string.key_restore);
                button.setOnClickListener(v -> launch(keyPicker, FilePick.KEY_MIMES));
                break;
            case FREE_SPACE:
                button.setText(R.string.patch_next_space);
                button.setOnClickListener(v -> Ui.start(this,
                        new Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------------------------ keys

    private interface OnPassword { void use(char[] password); }

    private void askPassword(int title, int message, int shortest, OnPassword then) {
        TextInputLayout field = new TextInputLayout(this);
        field.setHint(getString(R.string.key_password));
        field.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        TextInputEditText text = new TextInputEditText(field.getContext());
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.addView(text);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int side = Ui.dp(this, 24);
        box.setPadding(side, Ui.dp(this, 8), side, 0);
        box.addView(field);
        androidx.appcompat.app.AlertDialog dialog = GlassDialogs.builder(this).setTitle(title).setMessage(message)
                .setView(box).setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.ui_cancel, null).show();
        // Set here so a short password keeps the dialog open.
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            CharSequence typed = text.getText() == null ? "" : text.getText();
            if (typed.length() < shortest) {
                field.setError(getString(R.string.key_password_short, shortest));
                return;
            }
            char[] password = new char[typed.length()];
            for (int i = 0; i < password.length; i++) password[i] = typed.charAt(i);
            dialog.dismiss();
            then.use(password);
        });
    }

    private void writeKey(@Nullable Uri to) {
        char[] password = keyPassword;
        keyPassword = null;
        if (to == null || password == null) return;
        new Thread(() -> {
            boolean ok = false;
            try (java.io.OutputStream out = getContentResolver().openOutputStream(to)) {
                PatchKey key = PatchKey.load(InstalledInstagram.keyDir(this));
                key.write(out, password);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_BACKED_UP, key.sha256()).apply();
                ok = true;
            } catch (IOException | RuntimeException e) {
                ModuleLog.error("[patcher] could not back up the key", e);
            }
            boolean done = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Ui.toast(this, done ? R.string.key_saved : R.string.key_failed);
                refresh();
            });
        }, "ie-key-save").start();
    }

    private void readKey(Uri from, char[] password) {
        new Thread(() -> {
            PatchKey key = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(from)) {
                key = PatchKey.read(in, password);
                if (PatchKey.SHARED_SHA256.equals(key.sha256())) throw new IOException("this key is public");
            } catch (IOException | RuntimeException e) {
                ModuleLog.error("[patcher] could not read the key backup", e);
            }
            PatchKey read = key;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (read == null) {
                    Ui.toast(this, R.string.key_wrong);
                } else if (phone != null && phone.maker == InstalledInstagram.Maker.THIS_PHONE
                        && !read.sha256().equals(keySha)) {
                    GlassDialogs.builder(this).setTitle(R.string.key_replace_title).setMessage(R.string.key_replace)
                            .setPositiveButton(R.string.key_replace_ok, (d, w) -> useKey(read))
                            .setNegativeButton(R.string.ui_cancel, null).show();
                } else {
                    useKey(read);
                }
            });
        }, "ie-key-read").start();
    }

    private void useKey(PatchKey key) {
        try {
            key.save(InstalledInstagram.keyDir(this));
        } catch (IOException e) {
            ModuleLog.error("[patcher] could not keep the restored key", e);
            Ui.toast(this, R.string.key_failed);
            return;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_BACKED_UP, key.sha256()).apply();
        Ui.toast(this, R.string.key_restored);
        // Anything patched before carries the other key.
        if (!key.sha256().equals(keySha)) {
            forgetPatched();
            // The file waiting to install carries the old key: patch it again with this one.
            if (flow.stage == Stage.INSTALL) show(Stage.OPTIONS);
        }
        readPhone(null);
    }

    private void allow() {
        if (flow.patchedPackage == null) return;
        Ui.toast(this, CloneTrust.trust(this, flow.patchedPackage)
                ? R.string.patcher_trust_done : R.string.patcher_trust_failed);
        refresh();
    }

    // ------------------------------------------------------------------ view

    private void announce(String text) {
        if (barStatus != null) barStatus.announceForAccessibility(text);
    }

    /** The version of the picked Instagram, from the phone or the file's name; null when unknown. */
    @Nullable
    private String sourceVersion() {
        // Read from the file itself once patching got that far.
        if (flow.version != null && flow.version.version != null) return flow.version.version;
        if (flow.fromPhone && source != null) return source.version;
        if (flow.sourceName == null) return null;
        Matcher m = VERSION.matcher(flow.sourceName);
        return m.find() ? m.group(1) : null;
    }

    /** Short words on whether this version is one InstaEclipse was checked on. */
    private String support(@Nullable String version) {
        if (version == null) return getString(R.string.patch_support_later);
        switch (IgCompat.classify(version)) {
            case TESTED:
            case CHECKED_OFFLINE: return getString(R.string.patch_support_ok);
            case UNTESTED_BUILD: return getString(R.string.patch_support_build);
            case NEWER:
            case NEWER_ALPHA: return getString(R.string.patch_support_newer);
            case OLDER: return getString(R.string.patch_support_older);
            default: return getString(R.string.patch_support_later);
        }
    }

    private void refresh() {
        if (chosenRow == null || flow == null) return;
        // Android may have removed it to make room: never offer a missing file.
        if (flow.patchedApk != null && flow.worker == null && !flow.installing && !flow.saving
                && !flow.patchedApk.isFile()) {
            flow.patchedApk = null;
            if (flow.stage == Stage.INSTALL) flow.stage = Stage.OPTIONS;
        }
        boolean running = flow.worker != null, busy = running || flow.installing;
        Stage stage = flow.stage;
        for (int i = 0; i < pages.length; i++) pages[i].setVisibility(i == stage.ordinal() ? View.VISIBLE : View.GONE);
        // Done is ticked too once everything is done.
        int at = stage == Stage.DONE ? pages.length : stage.ordinal();
        String name = getString(STEP_NAMES[stage.ordinal()]);
        indicator.set(at, pages.length, getString(R.string.patch_step_of, stage.ordinal() + 1, pages.length, name));
        stepTitle.setText(name);

        // Source
        String version = sourceVersion();
        String support = support(version);
        if (flow.fromPhone && source != null) {
            chosenRow.title(getString(R.string.patch_version, source.version))
                    .support(getString(R.string.patch_from_phone_sub, support));
        } else if (flow.sourceUri != null) {
            chosenRow.title(version != null ? getString(R.string.patch_version, version)
                            : flow.sourceName == null ? String.valueOf(flow.sourceUri.getLastPathSegment()) : flow.sourceName)
                    .support(version != null && flow.sourceName != null
                            ? flow.sourceName + "\n" + support : support);
        } else {
            chosenRow.title(R.string.patch_source_none).support(phone != null
                    && phone.maker == InstalledInstagram.Maker.SHARED_KEY ? getString(R.string.patch_old_key)
                    : getString(R.string.patch_source_none_sub));
        }
        LeftoverPatch e = earlier;
        boolean offerEarlier = e != null && !busy && !flow.installed && e.file.isFile();
        earlierRow.setVisibility(offerEarlier ? View.VISIBLE : View.GONE);
        if (offerEarlier) {
            earlierRow.support(getString(R.string.patch_earlier_sub, e.version == null ? "" : e.version,
                    Formatter.formatShortFileSize(this, e.file.length())));
        }
        phoneRow.setVisibility(phoneUsable && !flow.fromPhone ? View.VISIBLE : View.GONE);
        if (source != null) {
            phoneRow.support(getString(source.maker == InstalledInstagram.Maker.META
                    ? R.string.patch_use_phone_meta : R.string.patch_use_phone_again, source.version));
        }
        phoneButton.setEnabled(!busy);
        pickButton.setText(flow.sourceUri == null ? R.string.ui_choose : R.string.ui_change);
        pickButton.setEnabled(!busy);

        // Options
        whatRow.title(version != null ? getString(R.string.patch_version, version)
                        : flow.sourceName != null ? flow.sourceName : getString(R.string.patch_what_file))
                .support(getString(R.string.patch_what_sub, BuildConfig.VERSION_NAME));
        // "The first time, it is removed" is only for a first patch, not for patching our own again.
        // Nothing to remove when that Instagram isn't installed at all.
        boolean first = phone == null || (phone.maker != InstalledInstagram.Maker.NONE && !phone.patched());
        // A separate copy leaves the Instagram you have alone.
        beforeNote.setVisibility(first && !cloneOn() ? View.VISIBLE : View.GONE);
        clone.setEnabled(!busy);
        clone.verdict(cloneOn() && cloneProblem != null ? CloneChoice.problemText(cloneProblem) : 0,
                cloneOn() && cloneUpdates);
        boolean keep = keepCopy();
        keepRow.setChecked(keep);
        whereRow.setVisibility(keep ? View.VISIBLE : View.GONE);
        whereRow.support(whereText());
        clearRow.support(filesSize < 0 ? null : filesSize == 0 ? getString(R.string.patch_clear_none)
                : getString(R.string.patch_clear_size, Formatter.formatShortFileSize(this, filesSize)));
        clearButton.setEnabled(!busy && !flow.saving && !flow.clearing && filesSize > 0);
        keyRow.support(keyBroken ? R.string.key_broken : keySha == null ? R.string.key_none
                : keySha.equals(prefs().getString(KEY_BACKED_UP, null)) ? R.string.key_saved : R.string.key_not_saved);
        keyButton.setEnabled(keySha != null && !busy);
        restoreButton.setEnabled(!busy);

        // Patch
        boolean listed = flow.checks.started();
        ((View) steps.getParent()).setVisibility(listed ? View.GONE : View.VISIBLE);
        steps.setText(R.string.patch_idle);
        checklist.setVisibility(listed ? View.VISIBLE : View.GONE);
        if (listed) checklist.show(flow.checks);
        askVersion();
        showProblem(patchProblemRow, patchProblemButton, stage == Stage.PATCH && !running);
        refreshLog();

        // Install
        if (flow.patchedApk != null) {
            readyRow.title(getString(R.string.patch_ready, flow.patchedVersion == null ? "" : flow.patchedVersion))
                    .support(getString(R.string.patch_ready_size,
                            Formatter.formatShortFileSize(this, flow.patchedApk.length())));
        }
        showCopy(copyRow, copyButton, true);
        showProblem(installProblemRow, installProblemButton, stage == Stage.INSTALL && !flow.installing);
        boolean removes = phone != null && flow.patchedApk != null
                && phone.fit(flow.patchedCode) != InstalledInstagram.Fit.OK;
        boolean fresh = phone != null && phone.maker == InstalledInstagram.Maker.NONE;
        // Patched again over our own patched Instagram: same signature, nothing to warn about.
        boolean again = phone != null && phone.patched() && !removes;
        removeNote.setVisibility(again ? View.GONE : View.VISIBLE);
        removeNote.title(removes ? R.string.patch_note_remove_title : fresh ? R.string.patch_note_new_title
                        : R.string.patch_note_update_title)
                .support(removes ? R.string.patch_note_remove : fresh ? R.string.patch_note_new
                        : R.string.patch_note_update);
        restoreNote.support(cloneOn() ? R.string.patch_note_restore_clone : R.string.patch_note_restore);

        // Done
        resultRow.title(flow.wasPatched ? R.string.patch_updated : R.string.patch_installed);
        showCopy(doneCopyRow, doneShareButton, false);
        spaceRow.setVisibility(flow.clearing || flow.freed > 0 || flow.originalKept ? View.VISIBLE : View.GONE);
        spaceRow.support(flow.clearing ? getString(R.string.patch_clearing)
                : flow.freed > 0 ? getString(R.string.patch_cleared, Formatter.formatShortFileSize(this, flow.freed))
                + (flow.originalKept ? "\n" + getString(R.string.patch_original_kept) : "")
                : flow.originalKept ? getString(R.string.patch_original_kept) : null);
        allowRow.setVisibility(!busy && flow.patchedPackage != null && !CloneTrust.hasSharedKey(this, flow.patchedPackage)
                && CloneTrust.installedClones(this).contains(flow.patchedPackage)
                && !CloneTrust.isTrusted(this, flow.patchedPackage) ? View.VISIBLE : View.GONE);
        linksRow.setVisibility(!busy && android.os.Build.VERSION.SDK_INT >= 31 && flow.patchedPackage != null
                && !ps.reso.instaeclipse.utils.core.KnownInstagrams.OFFICIAL.equals(flow.patchedPackage)
                && CloneTrust.installedClones(this).contains(flow.patchedPackage) ? View.VISIBLE : View.GONE);

        refreshBar(stage, running, busy, version, support);
        if (busy) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** The copy row: where it was saved (tap opens the folder, the button shares) or why it wasn't. */
    private void showCopy(Row row, MaterialButton button, boolean canSave) {
        PatchedCopy.Result c = flow.copy;
        if (flow.saving) {
            row.setVisibility(View.VISIBLE);
            row.title(R.string.patch_save_copy).support(getString(R.string.patch_saving));
            button.setEnabled(false);
            return;
        }
        if (c != null && c.ok) {
            row.setVisibility(View.VISIBLE);
            row.title(getString(R.string.patch_saved_to, c.place))
                    .support(getString(R.string.patch_saved_sub, Formatter.formatShortFileSize(this, c.size)));
            boolean shareable = c.uri != null && "content".equals(c.uri.getScheme());
            button.setText(shareable ? R.string.patch_share : R.string.patch_open_folder);
            button.setVisibility(View.VISIBLE);
            button.setEnabled(true);
            return;
        }
        if (!canSave || flow.patchedApk == null) {
            if (c != null && !c.ok) {
                row.setVisibility(View.VISIBLE);
                row.title(R.string.patch_save_copy).support(getString(R.string.patch_save_failed, c.error));
                button.setVisibility(View.GONE);
            } else {
                row.setVisibility(View.GONE);
            }
            return;
        }
        row.setVisibility(View.VISIBLE);
        row.title(R.string.patch_save_copy).support(c != null
                ? getString(R.string.patch_save_failed, c.error)
                : getString(R.string.patch_save_to_sub, whereText(),
                Formatter.formatShortFileSize(this, flow.patchedApk.length())));
        button.setText(c != null ? R.string.ui_try_again : R.string.patch_save);
        button.setVisibility(View.VISIBLE);
        button.setEnabled(!flow.installing && !flow.clearing);
    }

    private void showBar(LinearProgressIndicator bar, boolean on) {
        if (!on) {
            bar.setVisibility(bar == barProgress ? View.INVISIBLE : View.GONE);
            return;
        }
        int percent = flow.percent;
        if (percent < 0 != bar.isIndeterminate()) {
            // The indicator refuses to change mode while it is shown.
            bar.setVisibility(View.GONE);
            bar.setIndeterminate(percent < 0);
        }
        if (percent >= 0) bar.setProgressCompat(percent, true);
        bar.setVisibility(View.VISIBLE);
    }

    private void refreshBar(Stage stage, boolean running, boolean busy, @Nullable String version, String support) {
        showBar(barProgress, busy || flow.saving || flow.clearing);
        backButton.setText(stage == Stage.DONE ? R.string.patch_another : R.string.ui_back);
        backButton.setVisibility(stage == Stage.SOURCE || running ? View.GONE : View.VISIBLE);
        backButton.setEnabled(!busy && !flow.clearing && !flow.saving);
        nextButton.setEnabled(true);
        String status;
        switch (stage) {
            case SOURCE:
                nextButton.setText(R.string.patch_next);
                nextButton.setEnabled(hasSource());
                status = !hasSource() ? getString(R.string.patch_state_pick)
                        : version == null ? support : getString(R.string.patch_state_source, version, support);
                break;
            case OPTIONS:
                nextButton.setText(R.string.patch_start);
                boolean bad = cloneBad(false);
                nextButton.setEnabled(hasSource() && !flow.clearing && !bad);
                status = bad && CloneChoice.problemText(cloneProblem) != 0
                        ? getString(CloneChoice.problemText(cloneProblem)) : getString(R.string.patch_state_ready);
                break;
            case PATCH:
                if (running) {
                    nextButton.setText(R.string.patch_cancel);
                    nextButton.setEnabled(!flow.stopping);
                    // One bar for the whole run; the stage it is in shows under it.
                    status = flow.ask != null ? getString(R.string.patch_note_waiting) : flow.nowText(this);
                } else if (flow.patchedApk != null) {
                    nextButton.setText(R.string.patch_next);
                    status = getString(R.string.patch_state_install);
                } else {
                    nextButton.setText(R.string.ui_try_again);
                    status = flow.steps.isEmpty() ? getString(R.string.patch_state_ready)
                            : flow.steps.get(flow.steps.size() - 1);
                }
                break;
            case INSTALL:
                nextButton.setText(flow.installFailed ? R.string.ui_try_again : R.string.patch_install_again);
                nextButton.setEnabled(!flow.installing && !flow.saving && flow.patchedApk != null);
                status = flow.installing ? flow.percent < 0 ? getString(R.string.patch_pill_installing_wait)
                        : getString(R.string.patch_pill_installing, flow.percent)
                        : flow.installFailed ? getString(R.string.patch_not_installed)
                        : getString(R.string.patch_state_install);
                break;
            default:
                nextButton.setText(R.string.home_open_instagram);
                nextButton.setEnabled(flow.installed && flow.patchedPackage != null);
                status = flow.clearing ? getString(R.string.patch_clearing) : getString(R.string.patch_state_done);
        }
        barStatus.setText(status);
        logButton.setVisibility(stage.ordinal() >= Stage.PATCH.ordinal() || !flow.log.isEmpty()
                ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------ log sheet

    /** The live log in a sheet: follows new lines while it is at the end, Copy takes all of it. */
    private void openLog() {
        if (logSheet != null && logSheet.isShowing()) return;
        flow.showLog = true;
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(new com.google.android.material.bottomsheet.BottomSheetDragHandleView(this), Ui.matchWrap());

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPaddingRelative(Ui.dp(this, 24), 0, Ui.dp(this, 8), Ui.dp(this, 8));
        TextView title = Ui.text(this, R.style.TextAppearance_IE_M3_AppName, getString(R.string.patch_log_title));
        title.setAccessibilityHeading(true);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48));
        head.addView(ScreenHeader.iconButton(this, R.drawable.m3_copy, R.string.logs_copy, this::copyLog), ilp);
        head.addView(ScreenHeader.iconButton(this, R.drawable.m3_share, R.string.patch_share, this::shareLog),
                new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        head.addView(ScreenHeader.iconButton(this, R.drawable.m3_close, R.string.cos_store_close, sheet::dismiss),
                new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        box.addView(head, Ui.matchWrap());

        sheetLog = Ui.text(this, R.style.TextAppearance_IE_M3_Support, "");
        sheetLog.setTypeface(Typeface.MONOSPACE);
        sheetLog.setTextIsSelectable(true);
        int p = Ui.dp(this, 24);
        sheetLog.setPadding(p, 0, p, p);
        sheetScroll = new androidx.core.widget.NestedScrollView(this);
        sheetScroll.addView(sheetLog, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        // A fixed height, so the sheet doesn't grow under the finger as lines come in.
        int height = Math.round(getResources().getDisplayMetrics().heightPixels * 0.6f);
        box.addView(sheetScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(box, (v, insets) -> {
            int bottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom;
            v.setPadding(0, 0, 0, bottom);
            return insets;
        });

        sheet.setContentView(box);
        sheet.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.setOnDismissListener(d -> {
            if (logSheet == d) {
                logSheet = null;
                flow.showLog = false;
            }
        });
        logSheet = sheet;
        refreshLog();
        sheetScroll.post(this::scrollLogToEnd);
        sheet.show();
    }

    private void refreshLog() {
        if (logSheet == null || sheetLog == null) return;
        boolean atEnd = !sheetScroll.canScrollVertically(1);
        String text = flow.log.isEmpty() ? getString(R.string.patch_idle) : String.join("\n", flow.log);
        if (text.contentEquals(sheetLog.getText())) return;
        sheetLog.setText(text);
        // Follow new lines, unless the user scrolled up to read.
        if (atEnd) sheetScroll.post(this::scrollLogToEnd);
    }

    private void scrollLogToEnd() {
        if (sheetScroll == null || sheetLog == null) return;
        sheetScroll.scrollTo(0, Math.max(0, sheetLog.getHeight() - sheetScroll.getHeight()));
    }

    private void copyLog() {
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        if (cm == null) return;
        cm.setPrimaryClip(android.content.ClipData.newPlainText("InstaEclipse", String.join("\n", flow.log)));
        // Android 13+ shows its own copied preview; say it only on older ones.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, getString(R.string.ig_si_copied),
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /** Sends the log as text to the app the user picks (no account names or personal data in it). */
    private void shareLog() {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.patch_log_title))
                .putExtra(Intent.EXTRA_TEXT, String.join("\n", flow.log));
        Ui.start(this, Intent.createChooser(send, getString(R.string.patch_share)));
    }

    /** The worker waits: patch a version InstaEclipse wasn't checked on, or an older one, anyway? */
    private void askVersion() {
        PatchVersion.Check c = flow.ask;
        if (c == null) {
            if (askDialog != null) {
                androidx.appcompat.app.AlertDialog d = askDialog;
                askDialog = null;
                d.dismiss();
            }
            return;
        }
        if (askDialog != null && askDialog.isShowing()) return;
        String v = c.version == null || c.version.isEmpty() ? getString(R.string.patch_version_unknown_name) : c.version;
        StringBuilder body = new StringBuilder();
        switch (c.support) {
            case NEWER: body.append(getString(R.string.patch_ask_newer, v)); break;
            case OLDER: body.append(getString(R.string.patch_ask_older, v)); break;
            case UNKNOWN: body.append(getString(R.string.patch_ask_unknown)); break;
            default: break;
        }
        if (c.olderThanInstalled()) {
            if (body.length() > 0) body.append("\n\n");
            body.append(getString(R.string.patch_ask_below_installed, v, c.installedVersion));
        }
        askDialog = GlassDialogs.builder(this).setTitle(R.string.patch_ask_title).setMessage(body)
                .setCancelable(false)
                .setPositiveButton(R.string.patch_ask_go, (d, w) -> {
                    askDialog = null;
                    flow.answer(true);
                })
                .setNegativeButton(R.string.patch_cancel, (d, w) -> {
                    askDialog = null;
                    flow.answer(false);
                })
                .show();
    }

    // ------------------------------------------------------------------ clean-up

    /** Installed: removes what the user asked to remove, then says how much room it gave back. */
    private void afterInstall() {
        boolean clean = prefs().getBoolean(KEY_CLEAN, true);
        Uri original = prefs().getBoolean(KEY_DELETE_ORIGINAL, false) && !flow.fromPhone ? flow.sourceUri : null;
        if (!clean && original == null) {
            readFilesSize();
            return;
        }
        if (clean) flow.patchedApk = null;
        flow.clearing = true;
        refresh();
        android.content.Context app = getApplicationContext();
        PatchFlow f = flow;
        new Thread(() -> {
            long freed = clean ? PatcherFiles.clear(app, null) : 0;
            long gone = original == null ? 0 : PatcherFiles.deleteOriginal(app, original);
            if (gone > 0) freed += gone;
            long total = freed;
            runOnUiThread(() -> {
                f.clearing = false;
                if (original != null && gone >= 0 && original.equals(f.sourceUri)) {
                    f.sourceUri = null;
                    f.sourceName = null;
                }
                f.originalKept = original != null && gone < 0;
                if (f.originalKept) f.step(getString(R.string.patch_original_kept));
                if (total > 0) {
                    f.freed = total;
                    f.step(getString(R.string.patch_cleared, Formatter.formatShortFileSize(this, total)));
                }
                f.changed();
                if (isFinishing() || isDestroyed()) return;
                readFilesSize();
            });
        }, "ie-patch-clean").start();
    }

    /** The manual button: deletes every patcher file now. */
    private void clearFiles() {
        if (flow.worker != null || flow.installing || flow.saving || flow.clearing) return;
        flow.clearing = true;
        refresh();
        android.content.Context app = getApplicationContext();
        PatchFlow f = flow;
        new Thread(() -> {
            long freed = PatcherFiles.clear(app, null);
            runOnUiThread(() -> {
                f.clearing = false;
                if (f.patchedApk != null && !f.patchedApk.isFile()) f.patchedApk = null;
                f.changed();
                if (isFinishing() || isDestroyed()) return;
                ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, freed > 0
                        ? getString(R.string.patch_cleared, Formatter.formatShortFileSize(this, freed))
                        : getString(R.string.patch_clear_none), android.widget.Toast.LENGTH_LONG).show();
                readFilesSize();
            });
        }, "ie-patch-clear").start();
    }

    private void readFilesSize() {
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            long size = PatcherFiles.size(app);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                filesSize = size;
                refresh();
            });
        }, "ie-patch-size").start();
    }

    @Nullable
    private String folderName(@Nullable Uri folder) {
        if (folder == null) return null;
        try {
            DocumentFile doc = DocumentFile.fromTreeUri(this, folder);
            return doc == null ? null : doc.getName();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private String nameOf(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (RuntimeException ignored) { }
        return uri.getLastPathSegment();
    }
}
