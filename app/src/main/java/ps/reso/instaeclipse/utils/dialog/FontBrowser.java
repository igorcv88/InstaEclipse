package ps.reso.instaeclipse.utils.dialog;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.ui.CustomFontHook;
import ps.reso.instaeclipse.mods.ui.FontCatalog;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * "Browse" sheet for Custom font / Custom emoji: the free sets from {@link FontCatalog} with a
 * preview, name and size (text fonts grouped by style), and one "Licences and credits" row at the end. Tapping one downloads it with a
 * cancelable progress dialog, checks it and turns it on like a picked file; applies after restart.
 */
public final class FontBrowser {

    private static final String[] STYLES = {"clean", "round", "techy", "easy to read", "serif", "mono",
            "handwriting", "fun", "arabic"};
    private static final int[] STYLE_LABELS = {R.string.ig_font_style_clean, R.string.ig_font_style_round,
            R.string.ig_font_style_techy, R.string.ig_font_style_readable, R.string.ig_font_style_serif,
            R.string.ig_font_style_mono, R.string.ig_font_style_handwriting, R.string.ig_font_style_fun,
            R.string.ig_font_style_arabic};

    private FontBrowser() {}

    public static void show(Activity act, boolean emoji, Runnable onApplied) {
        if (emoji && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            IeToast.makeText(act, I18n.t(act, R.string.ig_emoji_needs_android10), Toast.LENGTH_LONG).show();
            return;
        }
        IeDialog sheet = new IeDialog(act);
        sheet.title(I18n.t(act, emoji ? R.string.ig_emoji_browse_title : R.string.ig_font_browse_title))
                .message(I18n.t(act, R.string.ig_font_browse_hint));
        TextView status = IgColorRemapEngine.withBypass(() -> {
            TextView t = new TextView(sheet.ctx);
            t.setText(I18n.t(act, R.string.ig_font_browse_loading));
            t.setTextColor(sheet.sub);
            t.setTextSize(14);
            t.setPadding(0, sheet.dp(8), 0, sheet.dp(8));
            return t;
        });
        sheet.view(status);
        sheet.show();
        new Thread(() -> {
            FontCatalog.Catalog c = FontCatalog.load(act);
            act.runOnUiThread(() -> {
                if (!sheet.isShowing()) return;
                List<FontCatalog.Entry> list = c == null ? null : emoji ? c.emoji : c.text;
                if (list == null || list.isEmpty()) {
                    status.setText(I18n.t(act, R.string.ig_font_browse_offline));
                    return;
                }
                status.setVisibility(View.GONE);
                fill(act, sheet, list, emoji, onApplied);
            });
        }, "ie-font-catalog").start();
    }

    private static void fill(Activity act, IeDialog sheet, List<FontCatalog.Entry> list, boolean emoji,
                             Runnable onApplied) {
        Map<FontCatalog.Entry, ImageView> previews = new LinkedHashMap<>();
        if (emoji) {
            for (FontCatalog.Entry e : list) sheet.grouped(row(act, sheet, e, previews, onApplied));
        } else {
            List<String> styles = new ArrayList<>(java.util.Arrays.asList(STYLES));
            for (FontCatalog.Entry e : list) if (!styles.contains(e.style)) styles.add(e.style);
            for (String style : styles) {
                boolean any = false;
                for (FontCatalog.Entry e : list) {
                    if (!style.equals(e.style)) continue;
                    if (!any) { sheet.view(sectionLabel(act, sheet, style)); any = true; }
                    sheet.grouped(row(act, sheet, e, previews, onApplied));
                }
            }
        }
        sheet.grouped(licencesRow(act, sheet, list));
        new Thread(() -> {
            for (Map.Entry<FontCatalog.Entry, ImageView> p : previews.entrySet()) {
                if (!sheet.isShowing()) return;
                Bitmap b = FontCatalog.preview(act, p.getKey());
                if (b == null) continue;
                ImageView iv = p.getValue();
                act.runOnUiThread(() -> {
                    iv.setImageBitmap(b);
                    iv.setVisibility(View.VISIBLE);
                });
            }
        }, "ie-font-previews").start();
    }

    private static TextView sectionLabel(Activity act, IeDialog sheet, String style) {
        int i = java.util.Arrays.asList(STYLES).indexOf(style);
        String label = i >= 0 ? I18n.t(act, STYLE_LABELS[i])
                : style.isEmpty() ? "" : Character.toUpperCase(style.charAt(0)) + style.substring(1);
        return IgColorRemapEngine.withBypass(() -> {
            TextView t = new TextView(sheet.ctx);
            t.setText(label);
            t.setTextColor(sheet.sub);
            t.setTextSize(14);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setPaddingRelative(sheet.dp(16), sheet.dp(10), sheet.dp(16), 0);
            return t;
        });
    }

    private static boolean isActive(FontCatalog.Entry e) {
        return e.isEmoji() ? FeatureFlags.customEmojiEnabled && e.id.equals(FeatureFlags.customEmojiCatalogId)
                : FeatureFlags.customFontEnabled && e.id.equals(FeatureFlags.customFontCatalogId);
    }

    private static View row(Activity act, IeDialog sheet, FontCatalog.Entry e,
                            Map<FontCatalog.Entry, ImageView> previews, Runnable onApplied) {
        boolean on = isActive(e);
        return IgColorRemapEngine.withBypass(() -> {
            LinearLayout row = new LinearLayout(sheet.ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(sheet.dp(64));
            row.setPaddingRelative(sheet.dp(16), sheet.dp(10), sheet.dp(16), sheet.dp(10));
            LinearLayout col = new LinearLayout(sheet.ctx);
            col.setOrientation(LinearLayout.VERTICAL);

            TextView name = new TextView(sheet.ctx);
            name.setText(e.name);
            name.setTextColor(on ? sheet.accent : sheet.text);
            name.setTextSize(16);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            col.addView(name);

            ImageView preview = new ImageView(sheet.ctx);
            preview.setAdjustViewBounds(true);
            preview.setScaleType(ImageView.ScaleType.FIT_START);
            // Text previews are black on transparent: show them in the text colour.
            if (!e.isEmoji()) preview.setColorFilter(sheet.text, PorterDuff.Mode.SRC_IN);
            preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            preview.setVisibility(View.GONE);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, sheet.dp(e.isEmoji() ? 32 : 28));
            plp.topMargin = sheet.dp(4);
            col.addView(preview, plp);
            previews.put(e, preview);

            TextView sub = new TextView(sheet.ctx);
            String size = android.text.format.Formatter.formatShortFileSize(sheet.ctx, e.bytes);
            if (e.bytes > FontCatalog.LARGE_BYTES) size += "  ·  " + I18n.t(sheet.ctx, R.string.ig_font_large_download);
            sub.setText(size);
            sub.setTextColor(sheet.sub);
            sub.setTextSize(14);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = sheet.dp(2);
            col.addView(sub, slp);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            if (on) {
                ImageView tick = new ImageView(sheet.ctx);
                tick.setImageDrawable(I18n.drawable(sheet.ctx, R.drawable.m3_check));
                tick.setImageTintList(ColorStateList.valueOf(sheet.accent));
                tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(sheet.dp(20), sheet.dp(20));
                tlp.setMarginStart(sheet.dp(8));
                row.addView(tick, tlp);
            }
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription(e.name + ", " + sub.getText());
            row.setSelected(on);
            row.setOnClickListener(v -> download(act, sheet, e, onApplied));
            return row;
        });
    }

    /** The one place that names every set with its licence and credit; each opens its full licence. */
    private static View licencesRow(Activity act, IeDialog sheet, List<FontCatalog.Entry> list) {
        return IgColorRemapEngine.withBypass(() -> {
            LinearLayout row = new LinearLayout(sheet.ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(sheet.dp(56));
            row.setPaddingRelative(sheet.dp(16), sheet.dp(10), sheet.dp(16), sheet.dp(10));
            TextView t = new TextView(sheet.ctx);
            t.setText(I18n.t(act, R.string.ig_font_licences_row));
            t.setTextColor(sheet.text);
            t.setTextSize(16);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ImageView chev = new ImageView(sheet.ctx);
            chev.setImageDrawable(I18n.drawable(sheet.ctx, R.drawable.ic_chevron_right));
            chev.setImageTintList(ColorStateList.valueOf(sheet.sub));
            if (chev.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL || act.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) chev.setScaleX(-1f);
            chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(chev, new LinearLayout.LayoutParams(sheet.dp(20), sheet.dp(20)));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> showLicences(act, list));
            return row;
        });
    }

    private static void showLicences(Activity act, List<FontCatalog.Entry> list) {
        IeDialog d = new IeDialog(act);
        d.title(I18n.t(act, R.string.ig_font_licences_row)).message(I18n.t(act, R.string.ig_font_licences_hint));
        for (FontCatalog.Entry e : list) {
            d.grouped(IgColorRemapEngine.withBypass(() -> {
                LinearLayout col = new LinearLayout(d.ctx);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setMinimumHeight(d.dp(56));
                col.setGravity(Gravity.CENTER_VERTICAL);
                col.setPaddingRelative(d.dp(16), d.dp(10), d.dp(16), d.dp(10));
                TextView name = new TextView(d.ctx);
                name.setText(e.name);
                name.setTextColor(d.text);
                name.setTextSize(16);
                name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                col.addView(name);
                StringBuilder sb = new StringBuilder();
                if (!e.licence.isEmpty()) sb.append(e.licence);
                if (!e.credit.isEmpty()) sb.append(sb.length() > 0 ? "\n" : "").append(e.credit);
                if (!e.source.isEmpty()) sb.append(sb.length() > 0 ? "\n" : "")
                        .append(I18n.t(act, R.string.ig_font_source, e.source));
                if (sb.length() > 0) {
                    TextView sub = new TextView(d.ctx);
                    sub.setText(sb);
                    sub.setTextColor(d.sub);
                    sub.setTextSize(14);
                    col.addView(sub);
                }
                col.setClickable(true);
                col.setFocusable(true);
                col.setContentDescription(e.name + ", " + sb);
                col.setOnClickListener(v -> showLicenceText(act, e));
                return col;
            }));
        }
        d.secondary(I18n.t(act, R.string.ig_font_licences_close), () -> {});
        d.show();
    }

    private static void showLicenceText(Activity act, FontCatalog.Entry e) {
        new Thread(() -> {
            String text = FontCatalog.licenceText(act, e);
            act.runOnUiThread(() -> {
                IeDialog d = new IeDialog(act);
                d.title(e.name);
                if (text == null) d.message(I18n.t(act, R.string.ig_font_browse_offline));
                else d.selectableText(text.trim(), 400).setSelection(0);
                d.secondary(I18n.t(act, R.string.ig_font_licences_close), () -> {});
                d.show();
            });
        }, "ie-font-licence").start();
    }

    private static void download(Activity act, IeDialog sheet, FontCatalog.Entry e, Runnable onApplied) {
        AtomicBoolean cancel = new AtomicBoolean();
        AtomicBoolean finished = new AtomicBoolean();
        IeDialog pd = new IeDialog(act);
        ProgressBar bar = new ProgressBar(pd.ctx, null, android.R.attr.progressBarStyleHorizontal);
        TextView amount = new TextView(pd.ctx);
        IgColorRemapEngine.withBypass(() -> {
            bar.setMax(1000);
            bar.setProgressTintList(ColorStateList.valueOf(pd.accent));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(pd.field));
            amount.setTextColor(pd.sub);
            amount.setTextSize(14);
        });
        String total = android.text.format.Formatter.formatShortFileSize(pd.ctx, e.bytes);
        amount.setText("0 / " + total);
        LinearLayout col = new LinearLayout(pd.ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, pd.dp(12)));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = pd.dp(8);
        col.addView(amount, alp);
        pd.title(I18n.t(act, R.string.ig_font_downloading, e.name)).view(col);
        pd.secondary(I18n.t(act, R.string.ig_dialog_cancel), () -> cancel.set(true));
        pd.onDismiss(() -> { if (!finished.get()) cancel.set(true); });
        pd.show();

        new Thread(() -> {
            int error = 0;
            boolean applied = false;
            try {
                if (FontCatalog.download(act, e, (done, all) -> act.runOnUiThread(() -> {
                    bar.setProgress((int) (done * 1000 / Math.max(1, all)));
                    amount.setText(android.text.format.Formatter.formatShortFileSize(pd.ctx, done) + " / " + total);
                }), cancel)) {
                    applied = CustomFontHook.applyDownloaded(act, e.isEmoji(), e.id);
                    if (!applied) error = R.string.ig_font_download_bad;
                }
            } catch (InterruptedIOException cancelled) {
                error = -1;
            } catch (FontCatalog.NoSpaceException full) {
                ModuleLog.error("(InstaEclipse | Font) download " + e.id + ": " + full.getMessage());
                error = R.string.ig_font_download_space;
            } catch (SecurityException bad) {
                ModuleLog.error("(InstaEclipse | Font) " + e.id + ": " + bad.getMessage());
                error = R.string.ig_font_download_bad;
            } catch (Throwable t) {
                ModuleLog.error("(InstaEclipse | Font) download " + e.id + ": " + t);
                error = cancel.get() ? -1 : R.string.ig_font_download_failed;
            }
            final int err = error;
            final boolean ok = applied;
            act.runOnUiThread(() -> {
                finished.set(true);
                if (pd.isShowing()) pd.dismiss();
                if (ok) {
                    if (sheet.isShowing()) sheet.dismiss();
                    if (onApplied != null) onApplied.run();
                    askRestart(act, e);
                } else if (err > 0) {
                    IeToast.makeText(act, I18n.t(act, err), Toast.LENGTH_LONG).show();
                }
            });
        }, "ie-font-download").start();
    }

    private static void askRestart(Activity act, FontCatalog.Entry e) {
        IeDialog dlg = new IeDialog(act)
                .title(I18n.t(act, e.isEmoji() ? R.string.ig_emoji_browse_title : R.string.ig_font_browse_title))
                .message(I18n.t(act, R.string.ig_font_ready, e.name));
        dlg.secondary(I18n.t(act, R.string.ig_profile_spoofer_restart_later), null);
        dlg.primary(I18n.t(act, R.string.ig_dialog_restart_now),
                () -> ps.reso.instaeclipse.utils.core.RestartActivity.restartHost(act));
        dlg.show();
    }
}
