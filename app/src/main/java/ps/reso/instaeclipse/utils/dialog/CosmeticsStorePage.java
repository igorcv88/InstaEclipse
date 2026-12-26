package ps.reso.instaeclipse.utils.dialog;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import ps.reso.instaeclipse.BuildConfig;
import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.extras.ChatBackdropHook;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticCatalog;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticStore;
import ps.reso.instaeclipse.ui.cosmetics.Cosmetics;
import ps.reso.instaeclipse.ui.cosmetics.PreviewWindow;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * Cosmetics > Get more: the hosted cosmetics catalog (COSMETICS-CATALOG.md) as a grouped list with
 * a search field and kind chips. Each row shows the preview, the size and the licence, and one
 * button that follows the state: Download, Use, Stop using, Update. The bin removes a download.
 * Downloads stay in Instagram's files and work offline; the list itself comes from the cache when
 * the catalog can't be reached, so downloaded items can still be used and removed.
 *
 * <p>Previews are small stills loaded only for the rows near the screen; rows that scroll far
 * away drop theirs. A download goes on when the list is closed and says when it is done.
 */
public final class CosmeticsStorePage {

    private static final String TAG = "(InstaEclipse | Cosmetics) ";

    /** Kind filters: chip label and the kinds it shows (empty = all). */
    private static final int[] CHIP_LABELS = {R.string.cos_kind_all, R.string.cos_kind_wallpapers, R.string.cos_kind_rings,
            R.string.cos_kind_chat, R.string.cos_kind_bars, R.string.cos_kind_typing, R.string.cos_kind_packs};
    private static final String[][] CHIP_KINDS = {
            {},
            {CosmeticCatalog.WALL_STATIC, CosmeticCatalog.WALL_MOVING, CosmeticCatalog.WALL_LIVE},
            {CosmeticCatalog.RING},
            {CosmeticCatalog.CHAT},
            {CosmeticCatalog.STORYBAR},
            {CosmeticCatalog.TYPING},
            {CosmeticCatalog.PACK},
    };
    public static final int FILTER_ALL = 0, FILTER_WALLPAPERS = 1;

    private final Activity act;
    private final IeDialog sheet;
    private final boolean dark;
    private final Runnable onChanged;
    private final LinearLayout chipRow, list;
    private final TextView status;
    private int filter;
    private String query = "";
    private final LinearLayout statusBox;
    private final TextView retry;
    private List<CosmeticCatalog.Item> items = new ArrayList<>();
    /** Row pictures of the rows near the screen only (PreviewWindow). */
    private final Map<String, Bitmap> previews = new HashMap<>();
    /** Ids near the screen, ids being loaded, ids whose picture couldn't be fetched. */
    private final Set<String> wanted = new HashSet<>(), loading = new HashSet<>(), failed = new HashSet<>();
    private ScrollView scroll;
    private boolean windowPosted;
    /** Downloads keep going after the list closes; a list opened again shows them. */
    private static final Map<String, AtomicBoolean> RUNNING = new ConcurrentHashMap<>();
    private static final Map<String, Integer> PERCENT = new ConcurrentHashMap<>();
    private static WeakReference<CosmeticsStorePage> open = new WeakReference<>(null);
    private static final ExecutorService PREVIEWS = Executors.newSingleThreadExecutor(r -> {
        Thread th = new Thread(r, "ie-cosmetics-previews");
        th.setDaemon(true);
        return th;
    });
    private boolean offline, catalogStale;

    private CosmeticsStorePage(Activity act, int filter, Runnable onChanged) {
        this.act = act;
        this.filter = filter;
        this.onChanged = onChanged;
        this.dark = Cosmetics.dark(act);
        sheet = new IeDialog(act);
        sheet.title(t(R.string.cos_store_title)).message(t(R.string.cos_store_hint));
        EditText search = sheet.input(t(R.string.cos_store_search));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                fillList();
            }
        });
        chipRow = IgColorRemapEngine.withBypass(() -> new LinearLayout(sheet.ctx));
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        HorizontalScrollView hs = IgColorRemapEngine.withBypass(() -> new HorizontalScrollView(sheet.ctx));
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(chipRow);
        hs.setPadding(0, sheet.dp(8), 0, sheet.dp(4));
        sheet.view(hs);
        statusBox = IgColorRemapEngine.withBypass(() -> new LinearLayout(sheet.ctx));
        statusBox.setOrientation(LinearLayout.VERTICAL);
        status = text(t(R.string.cos_store_loading), 14, sheet.sub, false);
        status.setPadding(sheet.dp(4), sheet.dp(8), sheet.dp(4), sheet.dp(8));
        statusBox.addView(status);
        retry = button(t(R.string.cos_store_retry), true);
        retry.setOnClickListener(v -> tryAgain());
        retry.setVisibility(View.GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, sheet.dp(48));
        rlp.gravity = Gravity.START;
        statusBox.addView(retry, rlp);
        sheet.view(statusBox);
        list = IgColorRemapEngine.withBypass(() -> new LinearLayout(sheet.ctx));
        list.setOrientation(LinearLayout.VERTICAL);
        sheet.view(list);
        sheet.onDismiss(() -> {
            // downloads go on (they say when they are done); the pictures are let go
            if (open.get() == this) open = new WeakReference<>(null);
            previews.clear();
            wanted.clear();
            if (onChanged != null) onChanged.run();
        });
        buildChips();
    }

    /** Opens the store; {@code filter} picks the first chip ({@link #FILTER_ALL}, {@link #FILTER_WALLPAPERS}). */
    public static void show(Activity act, int filter, Runnable onChanged) {
        CosmeticsStorePage p = new CosmeticsStorePage(act, filter, onChanged);
        p.sheet.show();
        open = new WeakReference<>(p);
        p.load(false);
    }

    private String t(int id) { return I18n.t(act, id); }

    private void load(boolean now) {
        new Thread(() -> {
            CosmeticCatalog.Catalog c = CosmeticCatalog.available() ? CosmeticCatalog.load(act, true, now) : null;
            boolean stale = c != null && CosmeticCatalog.lastFetchFailed;
            if (c != null && !stale) {
                try {
                    CosmeticCatalog.prunePreviews(act, c);
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "prune: " + t);
                }
            }
            List<CosmeticCatalog.Item> all = new ArrayList<>();
            Map<String, CosmeticCatalog.Item> byId = new LinkedHashMap<>();
            if (c != null) for (CosmeticCatalog.Item it : c.items) byId.put(it.id, it);
            // Downloads the catalog no longer lists (or offline): still shown, so they can be used and removed.
            for (CosmeticCatalog.Item it : CosmeticStore.installedItems(act)) if (!byId.containsKey(it.id)) byId.put(it.id, it);
            all.addAll(byId.values());
            boolean off = c == null;
            act.runOnUiThread(() -> {
                if (!sheet.isShowing()) return;
                items = all;
                offline = off;
                catalogStale = stale;
                fillList();
            });
        }, "ie-cosmetics-catalog").start();
    }

    /** Try again: the catalog from the server now, and the pictures that couldn't load. */
    private void tryAgain() {
        failed.clear();
        status.setText(t(R.string.cos_store_loading));
        retry.setVisibility(View.GONE);
        load(true);
    }

    // ── previews: only rows near the screen ──

    /** Looks at which rows are near the screen once the layout settles. */
    private void postWindow() {
        if (windowPosted) return;
        windowPosted = true;
        list.post(() -> {
            windowPosted = false;
            updateWindow();
        });
    }

    private void updateWindow() {
        if (!sheet.isShowing()) return;
        if (scroll == null) {
            for (android.view.ViewParent v = list.getParent(); v != null; v = v.getParent()) {
                if (v instanceof ScrollView sv) {
                    scroll = sv;
                    sv.getViewTreeObserver().addOnScrollChangedListener(this::postWindow);
                    break;
                }
            }
            if (scroll == null) return;
        }
        int y = scroll.getScrollY(), h = scroll.getHeight();
        if (h <= 0) {
            postWindow();
            return;
        }
        int minSide = sheet.dp(64);
        Set<String> near = new HashSet<>();
        for (ImageView iv : rowPictures()) {
            Object rowTag = iv.getParent() instanceof View r ? r.getTag() : null;
            if (!(rowTag instanceof String rt) || !rt.startsWith("row:")) continue;
            String id = rt.substring(4);
            int top = offsetIn(iv, scroll);
            if (PreviewWindow.near(top, top + iv.getHeight(), y, h)) {
                near.add(id);
                Bitmap b = previews.get(id);
                if (b != null) {
                    if (iv.getDrawable() == null) iv.setImageBitmap(b);
                } else if (!loading.contains(id) && !failed.contains(id)) {
                    CosmeticCatalog.Item it = itemById(id);
                    if (it != null && it.preview() != null) loadPreview(it, minSide);
                }
            } else if (iv.getDrawable() != null || previews.containsKey(id)) {
                iv.setImageDrawable(null);          // far away: let the bitmap go
                previews.remove(id);
            }
        }
        wanted.clear();
        wanted.addAll(near);
    }

    private List<ImageView> rowPictures() {
        List<ImageView> out = new ArrayList<>();
        collectPictures(list, out);
        return out;
    }

    private static void collectPictures(ViewGroup g, List<ImageView> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof ImageView iv && "pv".equals(iv.getTag())) out.add(iv);
            else if (c instanceof ViewGroup vg) collectPictures(vg, out);
        }
    }

    /** The top of {@code v} in {@code scroll}'s content. */
    private static int offsetIn(View v, View scroll) {
        int y = 0;
        View c = v;
        while (c != null && c != scroll) {
            y += c.getTop();
            if (!(c.getParent() instanceof View p)) break;
            if (p == scroll) break;
            c = p;
        }
        return y;
    }

    private CosmeticCatalog.Item itemById(String id) {
        for (CosmeticCatalog.Item it : items) if (it.id.equals(id)) return it;
        return null;
    }

    private void loadPreview(CosmeticCatalog.Item it, int minSide) {
        loading.add(it.id);
        PREVIEWS.execute(() -> {
            Bitmap b = null;
            boolean gone = !sheet.isShowing();
            if (!gone) {
                try {
                    b = CosmeticCatalog.previewThumb(act, it, minSide, true);
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "preview " + it.id + ": " + t);
                }
            }
            Bitmap done = b;
            act.runOnUiThread(() -> {
                loading.remove(it.id);
                if (!sheet.isShowing()) return;
                if (done == null) {
                    if (it.preview() != null) {
                        failed.add(it.id);
                        showStatus();
                    }
                    return;
                }
                if (!wanted.contains(it.id)) return;    // scrolled away meanwhile
                previews.put(it.id, done);
                View row = list.findViewWithTag("row:" + it.id);
                if (row != null && row.findViewWithTag("pv") instanceof ImageView iv) iv.setImageBitmap(done);
            });
        });
    }

    // ── chips ──

    private void buildChips() {
        chipRow.removeAllViews();
        for (int i = 0; i < CHIP_LABELS.length; i++) {
            final int k = i;
            boolean on = filter == k;
            TextView c = text(t(CHIP_LABELS[i]), 14, on ? sheet.onAccent : sheet.text, true);
            c.setBackground(sheet.round(on ? sheet.accent : sheet.field, 16));
            c.setPadding(sheet.dp(14), sheet.dp(7), sheet.dp(14), sheet.dp(7));
            c.setSelected(on);
            c.setOnClickListener(v -> {
                filter = k;
                buildChips();
                fillList();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(sheet.dp(8));
            chipRow.addView(c, lp);
        }
    }

    private boolean matches(CosmeticCatalog.Item it) {
        String[] kinds = CHIP_KINDS[filter];
        if (kinds.length > 0) {
            boolean any = false;
            for (String k : kinds) any |= k.equals(it.kind);
            if (!any) return false;
        }
        if (query.isEmpty()) return true;
        if (it.title.toLowerCase(Locale.ROOT).contains(query) || it.author.toLowerCase(Locale.ROOT).contains(query)) return true;
        for (String tag : it.tags) if (tag.contains(query)) return true;
        return kindLabel(it.kind).toLowerCase(Locale.ROOT).contains(query);
    }

    // ── list ──

    private void fillList() {
        list.removeAllViews();
        List<CosmeticCatalog.Item> mine = new ArrayList<>(), more = new ArrayList<>();
        for (CosmeticCatalog.Item it : items) {
            if (!matches(it)) continue;
            (CosmeticStore.isInstalled(act, it.id) ? mine : more).add(it);
        }
        showStatus();
        if (items.isEmpty()) return;
        if (!mine.isEmpty()) group(t(R.string.cos_store_downloaded), mine);
        if (!more.isEmpty()) group(t(R.string.cos_store_catalog), more);
        if (mine.isEmpty() && more.isEmpty()) {
            TextView none = text(t(R.string.cos_store_no_match), 14, sheet.sub, false);
            none.setPadding(sheet.dp(4), sheet.dp(12), sheet.dp(4), sheet.dp(12));
            list.addView(none);
        }
        long used = CosmeticStore.usedBytes(act);
        if (used > 0) {
            TextView u = text(String.format(t(R.string.cos_store_used), android.text.format.Formatter.formatShortFileSize(act, used)), 13, sheet.sub, false);
            u.setPadding(sheet.dp(4), sheet.dp(12), sheet.dp(4), sheet.dp(4));
            list.addView(u);
        }
        postWindow();
    }

    /** The line over the list: offline (with Try again), pictures that couldn't load, or nothing. */
    private void showStatus() {
        boolean noNet = offline || catalogStale;
        String msg = null;
        if (items.isEmpty()) msg = t(offline ? R.string.cos_store_offline : R.string.cos_store_empty);
        else if (noNet) msg = t(R.string.cos_store_offline);
        else if (!failed.isEmpty()) msg = t(R.string.cos_store_pictures_offline);
        status.setText(msg == null ? "" : msg);
        status.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        retry.setVisibility(noNet || !failed.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void group(String title, List<CosmeticCatalog.Item> rows) {
        TextView h = text(title, 14, sheet.sub, true);
        h.setPaddingRelative(sheet.dp(16), sheet.dp(14), sheet.dp(16), sheet.dp(6));
        list.addView(h);
        LinearLayout g = IgColorRemapEngine.withBypass(() -> new LinearLayout(sheet.ctx));
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(sheet.round(sheet.field, 26));
        g.setClipToOutline(true);
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                View line = new View(sheet.ctx);
                line.setBackgroundColor(sheet.line);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, sheet.dp(0.5f)));
                lp.setMarginStart(sheet.dp(92));
                g.addView(line, lp);
            }
            g.addView(row(rows.get(i)));
        }
        list.addView(g);
    }

    private View row(CosmeticCatalog.Item it) {
        boolean installed = CosmeticStore.isInstalled(act, it.id);
        boolean update = installed && CosmeticStore.hasUpdate(act, it);
        boolean used = installed && Cosmetics.isUsed(act, it, dark);
        boolean tooNew = CosmeticCatalog.needsNewerModule(it.minModule, BuildConfig.VERSION_NAME);
        boolean needs13 = Build.VERSION.SDK_INT < 33 && !CosmeticCatalog.WALL_STATIC.equals(it.kind)
                && !CosmeticCatalog.WALL_MOVING.equals(it.kind);
        return IgColorRemapEngine.withBypass(() -> {
            LinearLayout row = new LinearLayout(sheet.ctx);
            row.setTag("row:" + it.id);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(sheet.dp(88));
            row.setPaddingRelative(sheet.dp(12), sheet.dp(10), sheet.dp(8), sheet.dp(10));

            ImageView pv = new ImageView(sheet.ctx);
            pv.setTag("pv");
            pv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pv.setBackground(sheet.round(sheet.dark ? 0xFF2A2A2E : 0xFFE6E6EA, 14));
            pv.setClipToOutline(true);
            // TalkBack reaches the preview as its own button
            pv.setContentDescription(String.format(t(R.string.cos_store_preview_of), it.title));
            pv.setFocusable(true);
            Bitmap b = previews.get(it.id);
            if (b != null) pv.setImageBitmap(b);
            pv.setOnClickListener(v -> showPreview(it));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(sheet.dp(64), sheet.dp(64));
            plp.setMarginEnd(sheet.dp(12));
            row.addView(pv, plp);

            LinearLayout col = new LinearLayout(sheet.ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView name = text(it.title, 16, used ? sheet.accent : sheet.text, true);
            name.setMaxLines(2);
            col.addView(name);
            String size = android.text.format.Formatter.formatShortFileSize(sheet.ctx, it.downloadSize());
            String line = kindLabel(it.kind) + "  ·  " + size;
            TextView sub = text(line, 13, sheet.sub, false);
            col.addView(sub);
            String credit = String.format(t(R.string.cos_store_by), it.author) + "  ·  " + it.licence;
            if (tooNew) credit = t(R.string.cos_store_needs_newer);
            else if (needs13) credit = t(R.string.cos_store_needs_13);
            if (used) credit = t(R.string.cos_btn_in_use) + "  ·  " + credit;
            TextView cr = text(credit, 13, sheet.sub, false);
            cr.setMaxLines(2);
            col.addView(cr);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            TextView btn;
            AtomicBoolean run = RUNNING.get(it.id);
            if (run != null) {
                Integer pc = PERCENT.get(it.id);
                btn = button(pc == null ? "…" : pc + "%", false);
                btn.setContentDescription(t(R.string.cos_store_cancel));
                btn.setOnClickListener(v -> run.set(true));
                btn.setTag("btn:" + it.id);
            } else if (tooNew || needs13 && !installed && !it.isWallpaper()) {   // a live wallpaper still shows as a picture
                btn = null;                          // the line under the name says why
            } else if (!installed) {
                btn = button(t(R.string.cos_btn_download), true);
                btn.setOnClickListener(v -> download(it));
            } else if (update) {
                btn = button(t(R.string.cos_btn_update), true);
                btn.setOnClickListener(v -> download(it));
            } else if (used) {
                // tapping stops the look, so the button says that (the name in the accent colour shows it is in use)
                btn = button(t(R.string.cos_btn_stop), false);
                btn.setOnClickListener(v -> {
                    Cosmetics.stop(act, it, dark);
                    applied();
                });
            } else {
                btn = button(t(R.string.cos_btn_use), true);
                btn.setEnabled(!needs13 || it.isWallpaper());
                btn.setOnClickListener(v -> {
                    Cosmetics.use(act, it, dark);
                    applied();
                });
            }
            if (btn != null) {
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, sheet.dp(48));
                blp.setMarginStart(sheet.dp(8));
                row.addView(btn, blp);
            }
            if (installed && run == null) {
                ImageView more = new ImageView(sheet.ctx);
                more.setImageDrawable(I18n.drawable(sheet.ctx, R.drawable.ic_delete));
                more.setImageTintList(ColorStateList.valueOf(sheet.sub));
                more.setPadding(sheet.dp(12), sheet.dp(12), sheet.dp(12), sheet.dp(12));
                more.setContentDescription(t(R.string.cos_btn_remove));
                more.setOnClickListener(v -> confirmRemove(it));
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(sheet.dp(48), sheet.dp(48));
                mlp.setMarginStart(0);
                row.addView(more, mlp);
            }
            row.setContentDescription(it.title + ", " + line + ", " + credit);
            return row;
        });
    }

    private TextView button(String label, boolean filled) {
        TextView b = text(label, 14, filled ? sheet.onAccent : sheet.text, true);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(sheet.dp(64));
        b.setPadding(sheet.dp(12), 0, sheet.dp(12), 0);
        // 48 dp to touch, 40 dp to see
        android.graphics.drawable.GradientDrawable bg = sheet.round(filled ? sheet.accent : 0x00000000, 20);
        if (!filled) bg.setStroke(Math.max(1, sheet.dp(1)), sheet.sub);   // outlined: visible on the row's colour
        b.setBackground(new InsetDrawable(bg, 0, sheet.dp(4), 0, sheet.dp(4)));
        b.setMinHeight(sheet.dp(48));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private void applied() {
        Cosmetics.changed();
        ChatBackdropHook.refresh();
        fillList();
    }

    private void download(CosmeticCatalog.Item it) {
        if (RUNNING.containsKey(it.id)) return;
        AtomicBoolean cancel = new AtomicBoolean();
        RUNNING.put(it.id, cancel);
        PERCENT.remove(it.id);
        fillList();
        Runnable changed = onChanged;
        new Thread(() -> {
            String error = null;
            try {
                CosmeticStore.download(act, it, (done, total) -> {
                    int pc = total <= 0 ? 0 : (int) Math.min(99, done * 100 / total);
                    Integer old = PERCENT.put(it.id, pc);
                    if (old != null && old == pc) return;
                    act.runOnUiThread(() -> {
                        // only the button's text changes: rebuilding the list on every percent is slow
                        CosmeticsStorePage p = shown();
                        View v = p == null ? null : p.list.findViewWithTag("btn:" + it.id);
                        if (v instanceof TextView tv) tv.setText(pc + "%");
                    });
                }, cancel);
            } catch (SecurityException e) {
                error = t(R.string.cos_store_bad_file);
                ModuleLog.error(TAG + "refused " + it.id + ": " + e.getMessage());
            } catch (Throwable e) {
                if (!cancel.get()) error = t(R.string.cos_store_failed);
                ModuleLog.error(TAG + "download " + it.id + ": " + e);
            }
            String err = error;
            act.runOnUiThread(() -> {
                RUNNING.remove(it.id);
                PERCENT.remove(it.id);
                Cosmetics.changed();
                if (!cancel.get() && err == null) ChatBackdropHook.refresh();
                CosmeticsStorePage p = shown();
                if (p != null) {
                    if (err != null) IeToast.makeText(act, err, Toast.LENGTH_LONG).show();
                    p.fillList();
                } else if (!cancel.get()) {
                    // the list was closed while it downloaded: say how it ended
                    IeToast.makeText(act, err != null ? err : String.format(t(R.string.cos_store_done), it.title),
                            Toast.LENGTH_LONG).show();
                    if (changed != null && err == null) changed.run();
                }
            });
        }, "ie-cosmetics-download").start();
    }

    /** The store list that is open now, or null. */
    private static CosmeticsStorePage shown() {
        CosmeticsStorePage p = open.get();
        return p != null && p.sheet.isShowing() ? p : null;
    }

    private void confirmRemove(CosmeticCatalog.Item it) {
        IeDialog d = new IeDialog(act);
        d.title(it.title).message(t(R.string.cos_store_remove_body));
        d.secondary(t(R.string.cos_store_keep), null);
        d.primary(t(R.string.cos_btn_remove), () -> new Thread(() -> {
            // Removing also ends its use (or the next start would download it again); the
            // place goes back to its own look.
            act.runOnUiThread(() -> {
                Cosmetics.stop(act, it, true);
                Cosmetics.stop(act, it, false);
            });
            CosmeticStore.remove(act, it.id);
            act.runOnUiThread(this::applied);
        }, "ie-cosmetics-remove").start());
        d.show();
    }

    /** The preview at full size (from the cache, or fetched once) in a dialog with the details. */
    private void showPreview(CosmeticCatalog.Item it) {
        new Thread(() -> {               // not behind the list's queue: the tapped picture comes first
            Bitmap full = null;
            try {
                full = CosmeticCatalog.preview(act, it);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "preview " + it.id + ": " + t);
            }
            Bitmap b = full;
            act.runOnUiThread(() -> {
                if (sheet.isShowing()) showPreview(it, b);
            });
        }, "ie-cosmetics-preview").start();
    }

    private void showPreview(CosmeticCatalog.Item it, Bitmap b) {
        IeDialog d = new IeDialog(act);
        d.title(it.title);
        if (b != null) {
            ImageView iv = IgColorRemapEngine.withBypass(() -> new ImageView(d.ctx));
            iv.setAdjustViewBounds(true);
            iv.setImageBitmap(b);
            iv.setBackground(d.round(0x00000000, 20));
            iv.setClipToOutline(true);
            iv.setContentDescription(String.format(t(R.string.cos_store_preview_of), it.title));
            d.view(iv);
        }
        StringBuilder sb = new StringBuilder();
        sb.append(kindLabel(it.kind)).append("  ·  ")
                .append(android.text.format.Formatter.formatShortFileSize(act, it.downloadSize())).append('\n')
                .append(String.format(t(R.string.cos_store_by), it.author)).append("  ·  ").append(it.licence);
        if (!it.tags.isEmpty()) sb.append('\n').append(String.join(", ", it.tags));
        d.message(sb.toString());
        d.secondary(t(R.string.cos_store_close), null);
        d.show();
    }

    private String kindLabel(String kind) {
        switch (kind) {
            case CosmeticCatalog.WALL_STATIC: return t(R.string.cos_k_picture);
            case CosmeticCatalog.WALL_MOVING: return t(R.string.cos_k_video);
            case CosmeticCatalog.WALL_LIVE: return t(R.string.cos_k_live);
            case CosmeticCatalog.RING: return t(R.string.cos_k_ring);
            case CosmeticCatalog.CHAT: return t(R.string.cos_k_chat);
            case CosmeticCatalog.STORYBAR: return t(R.string.cos_k_bar);
            case CosmeticCatalog.TYPING: return t(R.string.cos_k_typing);
            case CosmeticCatalog.PACK: return t(R.string.cos_k_pack);
            default: return kind;
        }
    }

    private TextView text(String s, float sp, int color, boolean medium) {
        return IgColorRemapEngine.withBypass(() -> {
            TextView v = new TextView(sheet.ctx);
            v.setText(s);
            v.setTextSize(sp);
            v.setTextColor(color);
            if (medium) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            return v;
        });
    }
}
