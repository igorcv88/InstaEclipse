package ps.reso.instaeclipse.utils.dialog;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.extras.ChatBackdropHook;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.ui.wallpaper.ChatWallpapers;
import ps.reso.instaeclipse.ui.wallpaper.MovingScenes;
import ps.reso.instaeclipse.ui.wallpaper.OwnPicker;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticCatalog;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticStore;
import ps.reso.instaeclipse.ui.wallpaper.WallShaders;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperCatalog;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperSpec;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperStore;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperView;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * Cosmetics > Chat wallpaper. On top, two fixed choices: the Character scene (the Characters
 * living background, what a chat shows while nothing is picked) and Instagram's own. Under them
 * the tabs Live (shaders), Moving (tilt scenes),
 * Library (hosted images, downloaded when chosen) and Your own (photo, GIF or video from the
 * gallery). Cards show a still picture; only the chosen one plays, while on screen. The choice applies to all
 * chats or only the open one, per light / dark mode, with dim, blur, motion and readability options.
 */
public final class WallpaperBrowser {

    private static final int TAB_LIVE = 0, TAB_MOVING = 1, TAB_LIBRARY = 2, TAB_OWN = 3, TAB_CHARS = 4;
    private static int lastTab = TAB_LIVE;

    private final Activity act;
    private final IeDialog sheet;
    private final Runnable onChanged;
    private final String openThread;     // the chat the menu was opened from, or null
    private String thread;               // null = all chats
    private boolean dark;                // which mode's slot is being edited
    private WallpaperSpec spec;
    private int tab = lastTab;

    private final LinearLayout scopeRow, modeRow, choiceRow, tabRow, grid, options;
    private final List<WallpaperView> cards = new ArrayList<>();
    private final List<View> cardFrames = new ArrayList<>();
    private final List<String> cardKeys = new ArrayList<>();
    private WallpaperCatalog.Catalog catalog;
    private final Rect tmp = new Rect();

    private WallpaperBrowser(Activity act, Runnable onChanged) {
        this.act = act;
        this.onChanged = onChanged;
        sheet = new IeDialog(act);
        openThread = ChatBackdropHook.openThreadId();
        thread = openThread != null && (ChatWallpapers.hasOwn(openThread, true) || ChatWallpapers.hasOwn(openThread, false)) ? openThread : null;
        dark = (act.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        spec = currentSpec();
        scopeRow = row();
        modeRow = row();
        choiceRow = new LinearLayout(sheet.ctx);
        choiceRow.setOrientation(LinearLayout.VERTICAL);
        tabRow = row();
        grid = new LinearLayout(sheet.ctx);
        grid.setOrientation(LinearLayout.VERTICAL);
        options = new LinearLayout(sheet.ctx);
        options.setOrientation(LinearLayout.VERTICAL);
    }

    public static void show(Activity act, Runnable onChanged) {
        try {
            new WallpaperBrowser(act, onChanged).open();
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Wallpaper) page: " + t);
        }
    }

    /** Short label of the all-chats choice for the Cosmetics row. */
    public static String label(Activity act) {
        boolean dark = (act.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (ChatWallpapers.isDefault(null, dark) && characterOn()) return I18n.t(act, R.string.wp_character_scene);
        return name(act, ChatWallpapers.get(null, dark), null);
    }

    /** A character draws the living chat background (Sync with character, or the chat place's own). */
    private static boolean characterOn() {
        return WallpaperView.characterStyle("") > 0;
    }

    private void open() {
        sheet.title(t(R.string.wp_title));
        sheet.view(scopeRow);
        sheet.view(modeRow);
        sheet.view(choiceRow);
        sheet.view(options);
        sheet.view(tabRow);
        sheet.view(grid);
        sheet.view(globalSwitches());
        sheet.secondary(t(R.string.wp_remove), () -> {
            choose(null);
            if (onChanged != null) onChanged.run();
        });
        sheet.primary(t(R.string.wp_done), () -> { if (onChanged != null) onChanged.run(); });
        sheet.onDismiss(() -> {
            for (WallpaperView v : cards) v.release();
            cards.clear();
            livesOn.clear();
            ps.reso.instaeclipse.ui.seekbar.CardStills.cancelPending();
        });
        buildScope();
        buildTabs();
        buildGrid();
        buildOptions();
        grid.getViewTreeObserver().addOnScrollChangedListener(scrollWatch);
        grid.getViewTreeObserver().addOnGlobalLayoutListener(layoutWatch);
        sheet.show();
    }

    private final ViewTreeObserver.OnScrollChangedListener scrollWatch = () -> {
        ps.reso.instaeclipse.ui.seekbar.CardStills.scrolling();
        updateLive();
    };
    private final ViewTreeObserver.OnGlobalLayoutListener layoutWatch = this::updateLive;

    /** Only the chosen card plays, and only while it is on screen; the others hold their first frame. */
    private void updateLive() {
        for (WallpaperView v : cards) {
            boolean chosen = v.getParent() instanceof View p && p.isSelected();
            boolean on = chosen && v.isShown() && v.getGlobalVisibleRect(tmp) && tmp.height() > 0;
            v.setLive(on);
        }
    }

    // ── scope / mode / tabs ────────────────────────────────────────────

    private void buildScope() {
        scopeRow.removeAllViews();
        if (openThread != null) {
            scopeRow.addView(chip(t(R.string.wp_all_chats), thread == null, () -> { thread = null; reload(); }));
            scopeRow.addView(chip(t(R.string.wp_this_chat), thread != null, () -> { thread = openThread; reload(); }));
            scopeRow.setVisibility(View.VISIBLE);
        } else {
            scopeRow.setVisibility(View.GONE);
        }
        modeRow.removeAllViews();
        if (FeatureFlags.chatWallpaperSplit) {
            modeRow.addView(chip(t(R.string.wp_mode_dark), dark, () -> { dark = true; reload(); }));
            modeRow.addView(chip(t(R.string.wp_mode_light), !dark, () -> { dark = false; reload(); }));
            modeRow.setVisibility(View.VISIBLE);
        } else {
            modeRow.setVisibility(View.GONE);
        }
    }

    private void reload() {
        spec = currentSpec();
        buildScope();
        buildGrid();
        buildOptions();
    }

    private WallpaperSpec currentSpec() {
        if (thread != null && !ChatWallpapers.hasOwn(thread, dark)) {
            // A chat without its own starts from what it shows now.
            return ChatWallpapers.get(null, dark).copy();
        }
        return ChatWallpapers.get(thread, dark).copy();
    }

    private void buildTabs() {
        tabRow.removeAllViews();
        // "Your own" comes first, like in every Cosmetics grid.
        int[] order = {TAB_OWN, TAB_LIVE, TAB_CHARS, TAB_MOVING, TAB_LIBRARY};
        int[] labels = {R.string.wp_tab_own, R.string.wp_tab_live, R.string.wp_characters, R.string.wp_tab_moving, R.string.wp_tab_library};
        for (int i = 0; i < labels.length; i++) {
            final int k = order[i];
            String label = t(labels[i]);
            TextView c = chip(label, tab == k, () -> {
                tab = k;
                lastTab = k;
                buildTabs();
                buildGrid();
            });
            // Five tabs: each gets room by its word length, so a long one (Characters) doesn't break mid-word.
            ((LinearLayout.LayoutParams) c.getLayoutParams()).weight = 6 + label.length();
            c.setMaxLines(1);   // one line: the text shrinks a little instead of breaking a word
            c.setPadding(sheet.dp(3), c.getPaddingTop(), sheet.dp(3), c.getPaddingBottom());
            tabRow.addView(c);
        }
    }

    // ── grid ──────────────────────────────────────────────────────────

    private void buildGrid() {
        for (WallpaperView v : cards) v.release();
        cards.clear();
        stillSpecs.clear();
        livesOn.clear();
        ps.reso.instaeclipse.ui.seekbar.CardStills.cancelPending();
        cardFrames.clear();
        cardKeys.clear();
        grid.removeAllViews();
        buildChoices();
        switch (tab) {
            case TAB_LIVE: {
                List<View> list = new ArrayList<>();
                for (int i = 0; i < WallShaders.count(); i++)
                    list.add(card(new WallpaperSpec(WallpaperSpec.LIVE, WallShaders.KEYS[i]), liveName(act, i)));
                list.addAll(downloadedCards(CosmeticCatalog.WALL_LIVE));
                addPairs(list);
                grid.addView(getMoreRow());
                if (android.os.Build.VERSION.SDK_INT < 33) grid.addView(note(t(R.string.wp_live_needs_13)));
                break;
            }
            case TAB_CHARS:
                buildCharacters();
                break;
            case TAB_MOVING: {
                List<View> list = new ArrayList<>();
                for (int i = 0; i < MovingScenes.count(); i++)
                    list.add(card(new WallpaperSpec(WallpaperSpec.MOVING, MovingScenes.KEYS[i]), movingName(act, i)));
                addPairs(list);
                grid.addView(note(t(R.string.wp_moving_note)));
                break;
            }
            case TAB_LIBRARY: {
                List<View> mine = downloadedCards(CosmeticCatalog.WALL_STATIC, CosmeticCatalog.WALL_MOVING);
                if (!mine.isEmpty()) {
                    grid.addView(label(t(R.string.cos_store_downloaded)));
                    addPairs(mine);
                }
                grid.addView(getMoreRow());
                buildLibrary();
                break;
            }
            default:
                buildOwn();
        }
        grid.post(this::updateLive);
    }

    /** Cards for the downloaded catalog wallpapers of these kinds (Cosmetics > Get more). */
    private List<View> downloadedCards(String... kinds) {
        List<View> out = new ArrayList<>();
        for (CosmeticCatalog.Item it : CosmeticStore.installedItems(act)) {
            for (String k : kinds) {
                if (k.equals(it.kind)) out.add(card(new WallpaperSpec(WallpaperSpec.CATALOG, it.id), it.title));
            }
        }
        return out;
    }

    /** Opens the store on its wallpapers; coming back shows what was downloaded. */
    private View getMoreRow() {
        TextView b = note(t(R.string.wp_get_more));
        b.setTextColor(sheet.accent);
        b.setGravity(Gravity.CENTER);
        b.setPadding(sheet.dp(12), sheet.dp(14), sheet.dp(12), sheet.dp(14));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(v -> CosmeticsStorePage.show(act, CosmeticsStorePage.FILTER_WALLPAPERS, () -> {
            if (!sheet.isShowing()) return;
            spec = currentSpec();
            buildGrid();
            buildOptions();
        }));
        return b;
    }

    /** Every character's and country's own living scene, under its pack heading. */
    private void buildCharacters() {
        int[][] packs = ps.reso.instaeclipse.ui.seekbar.SeekBarStudioActivity.packs();
        int[] names = ps.reso.instaeclipse.ui.seekbar.SeekBarStudioActivity.packNames();
        for (int g = 0; g < packs.length; g++) {
            List<View> list = new ArrayList<>();
            for (int id : packs[g]) {
                if (id <= 0 || id == ps.reso.instaeclipse.ui.seekbar.CustomCharacter.STYLE
                        || ps.reso.instaeclipse.ui.seekbar.SeekBarArt.gone(id)
                        || id >= ps.reso.instaeclipse.ui.seekbar.SeekBarArt.NAMES.length) continue;
                list.add(card(new WallpaperSpec(WallpaperSpec.CHARACTER, String.valueOf(id)),
                        t(ps.reso.instaeclipse.ui.seekbar.SeekBarArt.NAMES[id])));
            }
            if (list.isEmpty()) continue;
            if (names[g] != 0) grid.addView(label(t(names[g])));
            addPairs(list);
        }
        if (android.os.Build.VERSION.SDK_INT < 33) grid.addView(note(t(R.string.wp_live_needs_13)));
    }

    /** Character scene and Instagram's own, above the tabs so they are there on every tab. */
    private void buildChoices() {
        choiceRow.removeAllViews();
        List<View> list = new ArrayList<>();
        list.add(card(new WallpaperSpec(WallpaperSpec.CHARACTER, ""), t(R.string.wp_character_scene)));
        list.add(card(new WallpaperSpec(WallpaperSpec.NONE, ""), t(R.string.wp_instagram)));
        addPairs(choiceRow, list, 132);
        choiceRow.addView(note(t(characterOn() ? R.string.wp_character_note : R.string.wp_character_off_note)));
    }

    private void addPairs(List<View> list) {
        addPairs(grid, list, 196);
    }

    private void addPairs(LinearLayout into, List<View> list, int heightDp) {
        for (int i = 0; i < list.size(); i += 2) {
            LinearLayout r = new LinearLayout(sheet.ctx);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.addView(list.get(i), cell(true));
            if (i + 1 < list.size()) r.addView(list.get(i + 1), cell(false));
            else r.addView(new View(sheet.ctx), cell(false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, sheet.dp(heightDp));
            lp.topMargin = sheet.dp(10);
            into.addView(r, lp);
        }
    }

    private LinearLayout.LayoutParams cell(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (first) lp.setMarginEnd(sheet.dp(5)); else lp.setMarginStart(sheet.dp(5));
        return lp;
    }

    /** A live card for a built-in wallpaper; tapping it chooses it. */
    private View card(WallpaperSpec s, String label) {
        FrameLayout f = frame();
        if (s.kind == WallpaperSpec.NONE) {
            f.setBackground(sheet.round(sheet.field, 20));
        } else if (s.kind == WallpaperSpec.CHARACTER && WallpaperView.characterStyle(s.key) <= 0) {
            // No character on: the choice shows nothing, say so on the card.
            f.setBackground(sheet.round(sheet.field, 20));
            TextView off = note(t(R.string.wp_character_none));
            off.setGravity(Gravity.CENTER);
            off.setPadding(sheet.dp(12), sheet.dp(8), sheet.dp(12), sheet.dp(36));
            f.addView(off, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else if (stillable(s)) {
            // A still picture of the wallpaper (drawn once off screen, kept); only the chosen card runs live.
            ImageView still = new ImageView(sheet.ctx);
            still.setScaleType(ImageView.ScaleType.FIT_XY);
            still.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            String sk = stillKey(s);
            still.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l > 0 && (r - l != or - ol || b - t != ob - ot))
                    ps.reso.instaeclipse.ui.seekbar.CardStills.show(still, sk, r - l, b - t, () -> stillView(s));
            });
            f.addView(still, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            stillSpecs.put(f, s);
        } else {
            WallpaperView v = new WallpaperView(sheet.ctx);
            v.setDarkMode(dark);
            v.setTiltEnabled(false);
            v.setSpec(s, true);
            f.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            cards.add(v);
        }
        f.addView(caption(label), captionParams());
        String key = s.kind + ":" + s.key;
        finishCard(f, key);
        f.setOnClickListener(x -> choose(s));
        return f;
    }

    private void finishCard(FrameLayout f, String key) {
        f.setContentDescription(((TextView) f.getChildAt(f.getChildCount() - 1)).getText());
        cardFrames.add(f);
        cardKeys.add(key);
        mark(f, key.equals(selKey()));
    }

    /**
     * Key of the card that is ringed. Nothing picked shows the Character scene when a character
     * is on (else Instagram's own); any Character scene pick rings the one card.
     */
    private String selKey() {
        if (spec.kind == WallpaperSpec.CHARACTER && !spec.key.isEmpty()) return WallpaperSpec.CHARACTER + ":" + spec.key;
        if (spec.kind == WallpaperSpec.CHARACTER
                || spec.isNone() && ChatWallpapers.isDefault(thread, dark) && characterOn())
            return WallpaperSpec.CHARACTER + ":";
        return spec.kind + ":" + spec.key;
    }

    /** Cards that show a still picture, with the wallpaper each stands for. */
    private final java.util.Map<View, WallpaperSpec> stillSpecs = new java.util.HashMap<>();
    /** The live wallpaper over the chosen still card, by card. */
    private final java.util.Map<View, WallpaperView> livesOn = new java.util.HashMap<>();

    /** Whether a card shows a still picture: built-in live and moving looks, character scenes, downloaded live ones. */
    private boolean stillable(WallpaperSpec s) {
        if (android.os.Build.VERSION.SDK_INT < 29) return false;
        if (WallpaperView.stillable(s)) return true;
        if (s.kind != WallpaperSpec.CATALOG) return false;
        CosmeticCatalog.Item it = CosmeticStore.installed(act, s.key);
        return it != null && CosmeticCatalog.WALL_LIVE.equals(it.kind) && android.os.Build.VERSION.SDK_INT >= 33;
    }

    /** What a card's still depends on: the look, its version (downloads), light or dark. */
    private String stillKey(WallpaperSpec s) {
        String v = "";
        if (s.kind == WallpaperSpec.CATALOG) {
            CosmeticCatalog.Item it = CosmeticStore.installed(act, s.key);
            v = it == null ? "" : "_v" + it.version();
        }
        if (s.kind == WallpaperSpec.CHARACTER) v = "_c" + WallpaperView.characterStyle(s.key);
        return "wp" + s.kind + "_" + s.key.replaceAll("[^A-Za-z0-9]", "") + v + (dark ? "_n" : "_d");
    }

    /** A detached wallpaper held at one moment, for a card's still picture. */
    private View stillView(WallpaperSpec s) {
        if (!sheet.isShowing()) return null;
        WallpaperView v = new WallpaperView(sheet.ctx);
        v.setDarkMode(dark);
        v.setTiltEnabled(false);
        v.setSpec(s, true);
        v.stillPicture();
        return v;
    }

    /** The chosen still card runs its wallpaper live on top of the picture; the others stop and free it. */
    private void setLive(View f, boolean on) {
        WallpaperSpec s = stillSpecs.get(f);
        if (s == null || !(f instanceof FrameLayout frame)) return;
        WallpaperView live = livesOn.get(f);
        if (on && live == null) {
            WallpaperView v = new WallpaperView(sheet.ctx);
            v.setDarkMode(dark);
            v.setTiltEnabled(false);
            v.setSpec(s, true);
            frame.addView(v, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            livesOn.put(f, v);
            cards.add(v);
            frame.post(this::updateLive);
        } else if (!on && live != null) {
            live.release();
            cards.remove(live);
            livesOn.remove(f);
            frame.removeView(live);
        }
    }

    private void mark(View f, boolean selected) {
        setLive(f, selected);
        GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(sheet.dp(20));
        ring.setColor(Color.TRANSPARENT);
        if (selected) ring.setStroke(sheet.dp(3), sheet.accent);
        f.setForeground(ring);
        f.setSelected(selected);
    }

    private void remark() {
        String now = selKey();
        for (int i = 0; i < cardFrames.size(); i++) mark(cardFrames.get(i), cardKeys.get(i).equals(now));
        updateLive();
    }

    private FrameLayout frame() {
        FrameLayout f = new FrameLayout(sheet.ctx);
        f.setClipToOutline(true);
        f.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), sheet.dp(20));
            }
        });
        f.setClickable(true);
        f.setFocusable(true);
        return f;
    }

    private TextView caption(CharSequence label) {
        return IgColorRemapEngine.withBypass(() -> {
            TextView c = new TextView(sheet.ctx);
            c.setText(label);
            c.setTextSize(13);
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setTextColor(Color.WHITE);
            c.setShadowLayer(sheet.dp(3), 0, sheet.dp(1), 0x99000000);
            c.setMaxLines(2);
            c.setEllipsize(android.text.TextUtils.TruncateAt.END);
            c.setPadding(sheet.dp(10), sheet.dp(18), sheet.dp(10), sheet.dp(8));
            c.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x8C000000, 0x00000000}));
            return c;
        });
    }

    private FrameLayout.LayoutParams captionParams() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
    }

    // ── library ───────────────────────────────────────────────────────

    private void buildLibrary() {
        if (!WallpaperCatalog.available()) {
            grid.addView(note(t(R.string.wp_library_offline)));
            return;
        }
        if (catalog != null) {
            fillLibrary();
            return;
        }
        TextView wait = note(t(R.string.wp_library_loading));
        grid.addView(wait);
        new Thread(() -> {
            WallpaperCatalog.Catalog c = WallpaperCatalog.load(act);
            act.runOnUiThread(() -> {
                if (!sheet.isShowing() || tab != TAB_LIBRARY) return;
                catalog = c;
                if (c == null || c.wallpapers.isEmpty()) {
                    wait.setText(t(R.string.wp_library_offline));
                    return;
                }
                grid.removeView(wait);
                fillLibrary();
            });
        }, "ie-wallpaper-catalog").start();
    }

    private void fillLibrary() {
        List<ImageView> previews = new ArrayList<>();
        List<WallpaperCatalog.Entry> entries = new ArrayList<>();
        for (WallpaperCatalog.Category cat : catalog.categories) {
            List<View> list = new ArrayList<>();
            for (WallpaperCatalog.Entry e : catalog.wallpapers) {
                if (!cat.id.equals(e.category)) continue;
                FrameLayout f = frame();
                f.setBackground(sheet.round(sheet.field, 20));
                ImageView iv = new ImageView(sheet.ctx);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                f.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                f.addView(caption(e.name), captionParams());
                finishCard(f, WallpaperSpec.LIBRARY + ":" + e.id);
                f.setOnClickListener(x -> pickLibrary(e));
                list.add(f);
                previews.add(iv);
                entries.add(e);
            }
            if (list.isEmpty()) continue;
            grid.addView(section(cat.name));
            addPairs(list);
        }
        grid.addView(note(t(R.string.wp_library_licence)));
        new Thread(() -> {
            for (int i = 0; i < entries.size(); i++) {
                if (!sheet.isShowing() || tab != TAB_LIBRARY) return;
                Bitmap b = WallpaperCatalog.preview(act, entries.get(i));
                if (b == null) continue;
                ImageView iv = previews.get(i);
                act.runOnUiThread(() -> iv.setImageBitmap(b));
            }
        }, "ie-wallpaper-previews").start();
    }

    private void pickLibrary(WallpaperCatalog.Entry e) {
        WallpaperSpec s = new WallpaperSpec(WallpaperSpec.LIBRARY, e.id);
        if (WallpaperStore.hasLibrary(act, e.id)) {
            choose(s);
            return;
        }
        AtomicBoolean cancel = new AtomicBoolean();
        AtomicBoolean finished = new AtomicBoolean();
        IeDialog pd = new IeDialog(act);
        ProgressBar bar = new ProgressBar(pd.ctx, null, android.R.attr.progressBarStyleHorizontal);
        IgColorRemapEngine.withBypass(() -> {
            bar.setMax(1000);
            bar.setProgressTintList(ColorStateList.valueOf(pd.accent));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(pd.field));
        });
        pd.title(I18n.t(act, R.string.wp_downloading, e.name)).view(bar);
        pd.secondary(I18n.t(act, R.string.ig_dialog_cancel), () -> cancel.set(true));
        pd.onDismiss(() -> { if (!finished.get()) cancel.set(true); });
        pd.show();
        new Thread(() -> {
            int err = 0;
            try {
                WallpaperCatalog.download(act, e, (done, all) -> act.runOnUiThread(() ->
                        bar.setProgress((int) (done * 1000 / Math.max(1, all)))), cancel);
            } catch (InterruptedIOException c) {
                err = -1;
            } catch (SecurityException bad) {
                ModuleLog.error("(InstaEclipse | Wallpaper) " + e.id + ": " + bad.getMessage());
                err = R.string.wp_download_bad;
            } catch (Throwable t) {
                ModuleLog.error("(InstaEclipse | Wallpaper) download " + e.id + ": " + t);
                err = cancel.get() ? -1 : R.string.wp_download_failed;
            }
            final int error = err;
            act.runOnUiThread(() -> {
                finished.set(true);
                if (pd.isShowing()) pd.dismiss();
                if (error == 0) choose(s);
                else if (error > 0) IeToast.makeText(act, I18n.t(act, error), Toast.LENGTH_LONG).show();
            });
        }, "ie-wallpaper-download").start();
    }

    // ── your own ──────────────────────────────────────────────────────

    private void buildOwn() {
        List<View> list = new ArrayList<>();
        FrameLayout add = frame();
        add.setBackground(sheet.round(sheet.field, 20));
        TextView plus = IgColorRemapEngine.withBypass(() -> {
            TextView p = new TextView(sheet.ctx);
            p.setText("+");
            p.setTextSize(40);
            p.setTextColor(sheet.accent);
            p.setGravity(Gravity.CENTER);
            return p;
        });
        add.addView(plus, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        add.addView(caption(t(R.string.wp_own_pick)), captionParams());
        finishCard(add, "add");
        add.setOnClickListener(x -> OwnPicker.launch(act, name -> {
            if (!sheet.isShowing()) return;
            WallpaperSpec s = new WallpaperSpec(WallpaperSpec.OWN, name);
            choose(s);
            buildGrid();
            editPosition();
        }));
        list.add(add);
        File any = WallpaperStore.ownFile(act, "x.webp");
        File[] files = any == null || any.getParentFile() == null ? null : any.getParentFile().listFiles();
        if (files != null) {
            java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File f : files) {
                if (!WallpaperStore.isOwnName(f.getName())) continue;
                WallpaperSpec s = new WallpaperSpec(WallpaperSpec.OWN, f.getName());
                int type = WallpaperStore.ownType(f.getName());
                list.add(card(s, t(type == WallpaperStore.TYPE_VIDEO ? R.string.wp_own_video
                        : type == WallpaperStore.TYPE_GIF ? R.string.wp_own_gif : R.string.wp_own_photo)));
            }
        }
        addPairs(list);
        grid.addView(note(t(R.string.wp_own_note)));
    }

    /** Drag to move, pinch to zoom, on a phone-shaped preview. */
    private void editPosition() {
        if (spec.kind != WallpaperSpec.LIBRARY && spec.kind != WallpaperSpec.OWN && spec.kind != WallpaperSpec.CATALOG) return;
        IeDialog ed = new IeDialog(act);
        WallpaperSpec work = spec.copy();
        WallpaperView v = new WallpaperView(ed.ctx);
        v.setDarkMode(dark);
        v.setTiltEnabled(false);
        v.setSpec(work, true);
        android.util.DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int w = ed.dp(200);
        int h = (int) (w * (float) Math.max(dm.heightPixels, dm.widthPixels) / Math.min(dm.heightPixels, dm.widthPixels));
        FrameLayout f = frame();
        f.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout box = new LinearLayout(ed.ctx);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(f, new LinearLayout.LayoutParams(w, h));
        float[] last = new float[2];
        ScaleGestureDetector pinch = new ScaleGestureDetector(ed.ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                work.zoom = Math.max(1f, Math.min(4f, work.zoom * d.getScaleFactor()));
                v.setSpec(work, true);
                return true;
            }
        });
        f.setOnTouchListener((view, e) -> {
            pinch.onTouchEvent(e);
            view.getParent().requestDisallowInterceptTouchEvent(true);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN || e.getPointerCount() > 1) {
                last[0] = e.getX();
                last[1] = e.getY();
            } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !pinch.isInProgress()) {
                float dx = e.getX() - last[0], dy = e.getY() - last[1];
                last[0] = e.getX();
                last[1] = e.getY();
                work.focusX = Math.max(0f, Math.min(1f, work.focusX - dx / (view.getWidth() * work.zoom)));
                work.focusY = Math.max(0f, Math.min(1f, work.focusY - dy / (view.getHeight() * work.zoom)));
                v.setSpec(work, true);
            }
            return true;
        });
        ed.title(t(R.string.wp_position)).message(t(R.string.wp_position_hint)).view(box);
        ed.secondary(I18n.t(act, R.string.ig_dialog_cancel), null);
        ed.primary(t(R.string.wp_save), () -> {
            spec.focusX = work.focusX;
            spec.focusY = work.focusY;
            spec.zoom = work.zoom;
            save();
        });
        ed.onDismiss(v::release);
        ed.show();
    }

    // ── options ───────────────────────────────────────────────────────

    private void buildOptions() {
        options.removeAllViews();
        if (spec.isNone()) return;
        options.addView(section(t(R.string.wp_options)));
        options.addView(slider(R.string.wp_dim, 80, spec.dim, p -> spec.dim = p));
        CosmeticCatalog.Item cat = spec.kind == WallpaperSpec.CATALOG ? CosmeticStore.installed(act, spec.key) : null;
        boolean catMedia = cat != null && (CosmeticCatalog.WALL_STATIC.equals(cat.kind) || CosmeticCatalog.WALL_MOVING.equals(cat.kind));
        boolean image = spec.kind == WallpaperSpec.LIBRARY || spec.kind == WallpaperSpec.OWN || catMedia;
        if (image) {
            options.addView(slider(R.string.wp_blur, 100, spec.blur, p -> spec.blur = p));
            boolean video = spec.kind == WallpaperSpec.OWN && WallpaperStore.ownType(spec.key) == WallpaperStore.TYPE_VIDEO
                    || cat != null && CosmeticCatalog.WALL_MOVING.equals(cat.kind);
            if (!video) {
                LinearLayout motion = row();
                int[] labels = {R.string.wp_motion_still, R.string.wp_motion_tilt, R.string.wp_motion_pan};
                for (int i = 0; i < 3; i++) {
                    final int m = i;
                    motion.addView(chip(t(labels[i]), spec.motion == i, () -> {
                        spec.motion = m;
                        save();
                        buildOptions();
                    }));
                }
                options.addView(label(t(R.string.wp_motion)));
                options.addView(motion);
            }
            options.addView(action(t(R.string.wp_position), this::editPosition));
        }
        if (spec.kind == WallpaperSpec.CHARACTER) {
            // A character scene runs live, live with tilt, or holds one frame (no battery use).
            LinearLayout motion = row();
            int[] labels = {R.string.wp_tab_live, R.string.wp_motion_tilt, R.string.wp_motion_still};
            for (int i = 0; i < 3; i++) {
                final int m = i;
                motion.addView(chip(t(labels[i]), spec.motion == i, () -> {
                    spec.motion = m;
                    save();
                    buildOptions();
                }));
            }
            options.addView(label(t(R.string.wp_motion)));
            options.addView(motion);
        }
        options.addView(toggle(t(R.string.wp_readable), t(R.string.wp_readable_note), spec.scrim, on -> {
            spec.scrim = on;
            save();
        }));
    }

    private View globalSwitches() {
        LinearLayout box = new LinearLayout(sheet.ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(section(t(R.string.wp_all_settings)));
        box.addView(toggle(t(R.string.wp_split), t(R.string.wp_split_note), FeatureFlags.chatWallpaperSplit, on -> {
            if (on && FeatureFlags.chatWallpaperLight.isEmpty()) FeatureFlags.chatWallpaperLight = FeatureFlags.chatWallpaper;
            FeatureFlags.chatWallpaperSplit = on;
            SettingsManager.saveAllFlags();
            dark = (act.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            reload();
            ChatBackdropHook.refresh();
        }));
        box.addView(toggle(t(R.string.wp_tilt), t(R.string.wp_tilt_note), FeatureFlags.chatWallpaperTilt, on -> {
            FeatureFlags.chatWallpaperTilt = on;
            SettingsManager.saveAllFlags();
            ChatBackdropHook.refresh();
        }));
        return box;
    }

    // ── saving ────────────────────────────────────────────────────────

    /**
     * Picks a wallpaper. NONE = Instagram's own, saved as a pick so the Character scene stays off;
     * null on a chat = follow all chats, null on all chats = Instagram's own.
     */
    private void choose(WallpaperSpec s) {
        WallpaperSpec next;
        if (s == null || s.isNone()) {
            next = new WallpaperSpec();
        } else {
            next = s.copy();
            // Keep the options the user set when switching pictures.
            if (!spec.isNone()) {
                next.dim = spec.dim;
                next.scrim = spec.scrim;
                if (next.kind == WallpaperSpec.CHARACTER && spec.kind == WallpaperSpec.CHARACTER) next.motion = spec.motion;
                if (next.kind == spec.kind && next.key.equals(spec.key)) next = spec.copy();
            }
        }
        spec = next;
        if (s == null && thread != null) ChatWallpapers.set(thread, dark, null);
        else save();
        if (s == null && thread != null) spec = currentSpec();
        remark();
        buildOptions();
    }

    private void save() {
        ChatWallpapers.set(thread, dark, spec);
        ChatBackdropHook.refresh();
        new Thread(() -> {
            try { ChatWallpapers.prune(act); } catch (Throwable ignored) {}
        }, "ie-wallpaper-prune").start();
    }

    // ── names ─────────────────────────────────────────────────────────

    static String name(Activity act, WallpaperSpec s, String fallback) {
        switch (s.kind) {
            case WallpaperSpec.LIVE: {
                int i = WallShaders.indexOf(s.key);
                return i < 0 ? s.key : liveName(act, i);
            }
            case WallpaperSpec.MOVING: {
                int i = MovingScenes.indexOf(s.key);
                return i < 0 ? s.key : movingName(act, i);
            }
            case WallpaperSpec.LIBRARY: {
                // "dark-03-night-forest" -> "Night forest"
                String n = s.key.replaceFirst("^[a-z]+-\\d+-", "").replace('-', ' ');
                return n.isEmpty() ? I18n.t(act, R.string.wp_tab_library) : Character.toUpperCase(n.charAt(0)) + n.substring(1);
            }
            case WallpaperSpec.OWN: return I18n.t(act, R.string.wp_tab_own);
            case WallpaperSpec.CATALOG: {
                CosmeticCatalog.Item it = CosmeticStore.installed(act, s.key);
                return it != null ? it.title : s.key;
            }
            case WallpaperSpec.CHARACTER: return I18n.t(act, R.string.wp_character_scene);
            default: return fallback != null ? fallback : I18n.t(act, R.string.wp_instagram);
        }
    }

    private static String liveName(Activity act, int i) {
        int id = act.getResources().getIdentifier("wp_live_" + WallShaders.KEYS[i], "string", ps.reso.instaeclipse.BuildConfig.APPLICATION_ID);
        return id == 0 ? WallShaders.EN_NAMES[i] : I18n.t(act, id);
    }

    private static String movingName(Activity act, int i) {
        int id = act.getResources().getIdentifier("wp_moving_" + MovingScenes.KEYS[i], "string", ps.reso.instaeclipse.BuildConfig.APPLICATION_ID);
        return id == 0 ? MovingScenes.EN_NAMES[i] : I18n.t(act, id);
    }

    // ── small views ───────────────────────────────────────────────────

    private String t(int res) { return I18n.t(act, res); }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(sheet.ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, sheet.dp(4), 0, sheet.dp(4));
        return r;
    }

    private TextView chip(CharSequence label, boolean active, Runnable click) {
        return IgColorRemapEngine.withBypass(() -> {
            TextView c = new TextView(sheet.ctx);
            c.setText(label);
            c.setTextSize(13);
            c.setGravity(Gravity.CENTER);
            c.setMaxLines(2);
            // Long words (Russian, Greek, French) shrink a little instead of breaking mid-word.
            c.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            c.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
            c.setMinHeight(sheet.dp(40));
            c.setPadding(sheet.dp(6), sheet.dp(8), sheet.dp(6), sheet.dp(8));
            c.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            c.setTextColor(active ? sheet.onAccent : sheet.text);
            GradientDrawable bg = sheet.round(active ? sheet.accent : sheet.field, 24);
            if (!active) bg.setStroke(Math.max(1, sheet.dp(1)), sheet.border);
            c.setBackground(bg);
            c.setSelected(active);
            c.setOnClickListener(v -> click.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginEnd(sheet.dp(6));
            c.setLayoutParams(lp);
            return c;
        });
    }

    private TextView section(CharSequence s) {
        return IgColorRemapEngine.withBypass(() -> {
            TextView l = new TextView(sheet.ctx);
            l.setText(s);
            l.setTextSize(14);
            l.setTypeface(Typeface.DEFAULT_BOLD);
            l.setTextColor(sheet.sub);
            l.setPaddingRelative(sheet.dp(4), sheet.dp(18), 0, sheet.dp(2));
            return l;
        });
    }

    private TextView label(CharSequence s) {
        return IgColorRemapEngine.withBypass(() -> {
            TextView l = new TextView(sheet.ctx);
            l.setText(s);
            l.setTextSize(15);
            l.setTextColor(sheet.text);
            l.setPaddingRelative(sheet.dp(4), sheet.dp(10), 0, sheet.dp(2));
            return l;
        });
    }

    private TextView note(CharSequence s) {
        return IgColorRemapEngine.withBypass(() -> {
            TextView l = new TextView(sheet.ctx);
            l.setText(s);
            l.setTextSize(13);
            l.setTextColor(sheet.sub);
            l.setPadding(sheet.dp(4), sheet.dp(10), sheet.dp(4), sheet.dp(4));
            return l;
        });
    }

    private TextView action(CharSequence s, Runnable r) {
        TextView a = label(s);
        IgColorRemapEngine.withBypass(() -> a.setTextColor(sheet.accent));
        a.setTypeface(Typeface.DEFAULT_BOLD);
        a.setMinHeight(sheet.dp(48));
        a.setGravity(Gravity.CENTER_VERTICAL);
        a.setOnClickListener(v -> r.run());
        return a;
    }

    private interface IntSink { void set(int v); }

    private View slider(int labelRes, int max, int value, IntSink sink) {
        LinearLayout box = new LinearLayout(sheet.ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView l = label(t(labelRes) + "  " + value + "%");
        box.addView(l);
        SeekBar s = IgColorRemapEngine.withBypass(() -> {
            SeekBar b = new SeekBar(sheet.ctx);
            b.setMax(max);
            b.setProgress(value);
            b.setProgressTintList(ColorStateList.valueOf(sheet.accent));
            b.setThumbTintList(ColorStateList.valueOf(sheet.accent));
            b.setProgressBackgroundTintList(ColorStateList.valueOf(sheet.border));
            return b;
        });
        s.setContentDescription(t(labelRes));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                l.setText(t(labelRes) + "  " + p + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {
                sink.set(b.getProgress());
                save();
            }
        });
        box.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, sheet.dp(40)));
        return box;
    }

    private View toggle(CharSequence title, CharSequence sub, boolean on, java.util.function.Consumer<Boolean> change) {
        return IgColorRemapEngine.withBypass(() -> {
            LinearLayout r = new LinearLayout(sheet.ctx);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(sheet.dp(56));
            LinearLayout texts = new LinearLayout(sheet.ctx);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView a = new TextView(sheet.ctx);
            a.setText(title);
            a.setTextSize(15);
            a.setTextColor(sheet.text);
            TextView b = new TextView(sheet.ctx);
            b.setText(sub);
            b.setTextSize(13);
            b.setTextColor(sheet.sub);
            texts.addView(a);
            texts.addView(b);
            texts.setPaddingRelative(sheet.dp(4), 0, sheet.dp(8), 0);
            r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            android.widget.Switch sw = new android.widget.Switch(sheet.ctx);
            sw.setChecked(on);
            int[][] states = {{android.R.attr.state_checked}, {}};
            sw.setThumbTintList(new ColorStateList(states, new int[]{sheet.accent, sheet.sub}));
            sw.setTrackTintList(new ColorStateList(states, new int[]{(sheet.accent & 0x00FFFFFF) | 0x80000000, sheet.border}));
            sw.setContentDescription(title);
            sw.setOnCheckedChangeListener((x, c) -> change.accept(c));
            r.addView(sw);
            r.setOnClickListener(x -> sw.toggle());
            return r;
        });
    }
}
