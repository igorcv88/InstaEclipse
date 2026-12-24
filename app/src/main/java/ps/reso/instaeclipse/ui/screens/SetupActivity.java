package ps.reso.instaeclipse.ui.screens;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.glass.GlassDialogs;
import ps.reso.instaeclipse.ui.kit.Row;
import ps.reso.instaeclipse.ui.kit.RowGroup;
import ps.reso.instaeclipse.ui.kit.SubScreenActivity;
import ps.reso.instaeclipse.ui.kit.Ui;
import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.core.IgCompat;
import ps.reso.instaeclipse.utils.core.RemotePrefsMirror;
import ps.reso.instaeclipse.utils.links.AppLinks;
import ps.reso.instaeclipse.utils.links.ShizukuShell;
import ps.reso.instaeclipse.utils.patcher.InstalledInstagram;
import ps.reso.instaeclipse.utils.patcher.PatcherActivity;
import ps.reso.instaeclipse.utils.patcher.SetupAdvice;

/** Looks at the phone, recommends one way to get InstaEclipse running, and lists the others. */
public final class SetupActivity extends SubScreenActivity {
    /** Where Vector is released (JingMatrix's LSPosed). */
    public static final String VECTOR_URL = "https://github.com/JingMatrix/Vector/releases/latest";

    @Nullable private InstalledInstagram instagram;
    @Nullable private SetupAdvice advice;

    @NonNull @Override protected CharSequence title() { return getString(R.string.setup_title); }

    @Override
    protected void build(@NonNull LinearLayout screen, @Nullable Bundle state) {
        RowGroup top = Ui.section(screen, getString(R.string.setup_for_you));
        if (instagram == null || advice == null) {
            top.addView(new Row(this).title(R.string.setup_checking));
            return;
        }
        recommend(top);

        RowGroup phone = Ui.section(screen, getString(R.string.setup_phone));
        phone.addView(new Row(this).title(R.string.setup_instagram).support(instagramText()));
        phone.addView(shizukuRow());

        RowGroup other = Ui.section(screen, getString(R.string.setup_other));
        boolean again = advice == SetupAdvice.PATCH_AGAIN || advice == SetupAdvice.NEW_KEY;
        if (advice == SetupAdvice.PATCH || advice == SetupAdvice.PATCHED || again) {
            other.addView(new Row(this).title(R.string.setup_framework_alt).support(R.string.setup_framework_other_sub)
                    .opens(() -> showRootSteps(this)));
        }
        if (advice != SetupAdvice.PATCH && !again) {
            other.addView(new Row(this).title(R.string.setup_patch).support(R.string.setup_patch_other_sub)
                    .opens(() -> patch(false)));
        }
        if (advice != SetupAdvice.GET_INSTAGRAM) {
            other.addView(new Row(this).title(R.string.get_title).support(R.string.home_get_sub)
                    .opens(this::getInstagram));
        }
    }

    private void recommend(RowGroup top) {
        Row row = new Row(this);
        switch (advice) {
            case READY: row.title(R.string.setup_ready).support(R.string.setup_ready_sub); break;
            case PATCHED: row.title(R.string.setup_patched).support(R.string.setup_patched_sub); break;
            case GET_INSTAGRAM:
                row.title(R.string.setup_get).support(R.string.setup_get_sub)
                        .button(getString(R.string.setup_start), true, this::getInstagram);
                break;
            case NEW_KEY:
                row.title(R.string.setup_new_key).support(R.string.setup_new_key_sub)
                        .button(getString(R.string.setup_start), true, () -> patch(true));
                break;
            case PATCH_AGAIN:
                row.title(R.string.setup_again).support(R.string.setup_again_sub)
                        .button(getString(R.string.setup_start), true, () -> patch(true));
                break;
            default:
                row.title(R.string.setup_patch).support(R.string.setup_patch_sub)
                        .button(getString(R.string.setup_start), true, () -> patch(false));
        }
        top.addView(row);
    }

    private String instagramText() {
        String override = ps.reso.instaeclipse.fragments.HomeFragment.versionOverride();
        String version = override != null ? override : instagram.version;
        String text;
        switch (instagram.maker) {
            case NONE: return getString(R.string.get_none);
            case META: text = getString(R.string.setup_by_meta, version); break;
            case OTHER: text = getString(R.string.setup_by_other, version); break;
            default: text = getString(R.string.setup_by_us, version);
        }
        // Said here, before patching, in the same words Home and Get Instagram use.
        String support = supportText(this, version);
        return support == null ? text : text + "\n" + support;
    }

    /**
     * How far InstaEclipse supports {@code version}, or null when it is a checked build. The same
     * classification as Home's status and Get Instagram's "tested" version.
     */
    @Nullable
    static String supportText(Context ctx, @Nullable String version) {
        if (version == null) return null;
        IgCompat.Status st = IgCompat.classify(version);
        if (IgCompat.isVerified(st)) return null;
        // The patcher's words for the same thing.
        switch (st) {
            case OLDER: return ctx.getString(R.string.patch_support_older);
            case NEWER: case NEWER_ALPHA: return ctx.getString(R.string.patch_support_newer);
            default: return ctx.getString(R.string.patch_support_build);
        }
    }

    /** Root: what to do in Vector, with a button to get it. Also used by Help. */
    public static void showRootSteps(Context ctx) {
        GlassDialogs.builder(ctx).setTitle(R.string.setup_framework_alt)
                .setMessage(R.string.setup_root_steps)
                .setPositiveButton(R.string.home_get_vector, (d, w) -> Ui.openUrl(ctx, VECTOR_URL))
                .setNegativeButton(R.string.ig_dialog_close, null).show();
    }

    private Row shizukuRow() {
        Row row = new Row(this).title(R.string.links_shizuku);
        if (ShizukuShell.allowed()) {
            return row.support(R.string.setup_shizuku_on);
        }
        if (ShizukuShell.running()) {
            row.support(R.string.setup_shizuku_ask).button(getString(R.string.setup_allow), false, () ->
                    ShizukuShell.ask(ok -> runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (!ok) Ui.toast(this, R.string.links_shizuku_denied);
                        rebuild();
                    })));
        } else if (ShizukuShell.installed(this)) {
            row.support(R.string.setup_shizuku_stopped).button(getString(R.string.ui_open), false, () -> {
                Intent open = AppLinks.openShizuku(this);
                if (open != null) Ui.start(this, open);
            });
        } else {
            row.support(R.string.setup_shizuku_none);
        }
        return row;
    }

    private void patch(boolean again) {
        startActivity(new Intent(this, PatcherActivity.class).putExtra(PatcherActivity.EXTRA_USE_INSTALLED, again));
    }

    private void getInstagram() {
        startActivity(new Intent(this, GetInstagramActivity.class));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Context app = getApplicationContext();
        new Thread(() -> {
            String pkg = AppLinks.instagram(app);
            InstalledInstagram found = InstalledInstagram.read(app, pkg == null ? CommonUtils.IG_PACKAGE_NAME : pkg);
            SetupAdvice what = SetupAdvice.of(RemotePrefsMirror.isConnected(), found);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                instagram = found;
                advice = what;
                rebuild();
            });
        }, "ie-setup").start();
    }
}
