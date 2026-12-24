package ps.reso.instaeclipse.utils.dialog;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.feed.LikeAnimationHook;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Chooser for the double-tap like animation ({@link FeatureFlags#customLikeAnimation} and
 * {@link FeatureFlags#likeAnimation}): a grid of cards. First Instagram's own choice (off), then
 * Random, then each of Instagram's animations with a still frame of it and its name. Tapping a
 * card picks it right away and plays that animation once; Done or the close button closes.
 * Without the hook (other Instagram versions, or in the app) the cards show a heart instead.
 */
public final class LikeAnimationPicker {
    private static final String TAG = "(InstaEclipse | LikeAnimation): ";
    private LikeAnimationPicker() {}

    public static void show(Context context, Runnable onChanged) {
        IeDialog dlg = new IeDialog(context);
        Context ctx = dlg.ctx;
        String[] styles = LikeAnimationHook.available();
        boolean previews = LikeAnimationHook.canPreview();
        // Card 0 is "Your own" (a picture or GIF through Characters), then Instagram's, Random and the styles.
        int n = styles.length + 3;
        Cell[] cells = new Cell[n];
        Handler main = new Handler(Looper.getMainLooper());

        int widthDp = (int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.92f / dlg.d) - 36;
        int columns = widthDp >= 520 ? 4 : 3;
        LinearLayout grid = new LinearLayout(ctx);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        for (int i = 0; i < n; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = dlg.dp(8);
                grid.addView(row, rlp);
            }
            String style = i >= 3 ? styles[i - 3] : null;
            String label = i == 0 ? I18n.t(ctx, R.string.sb_pack_yours)
                    : i == 1 ? I18n.t(ctx, R.string.feed_like_anim_default)
                    : i == 2 ? I18n.t(ctx, R.string.feed_like_anim_random) : name(ctx, style);
            Cell c = new Cell(dlg, label, style);
            cells[i] = c;
            if (i == 0) c.icon(R.drawable.ic_ui_gallery);
            else if (i == 1) c.icon(R.drawable.ic_ui_heart);
            else if (i == 2) c.icon(R.drawable.ic_ui_sparkle);
            else if (!previews || !c.still()) c.icon(R.drawable.ic_ui_heart);
            if (i == 2) c.pool = styles;
            final int idx = i;
            c.root.setOnClickListener(v -> {
                if (idx == 0) {
                    // Your own picture plays through Characters: hand the like to it and open the
                    // Characters screen, where "Your own" is the first card of every place.
                    FeatureFlags.likeFollowsCharacters = true;
                    SettingsManager.saveAllFlags();
                    if (onChanged != null) onChanged.run();
                    dlg.dismiss();
                    ps.reso.instaeclipse.utils.core.ModuleActivityLauncher.launch(context,
                            ps.reso.instaeclipse.utils.ipc.BrokerPayload.SEEK_BAR, null);
                    return;
                }
                if (idx == 1) {
                    FeatureFlags.customLikeAnimation = false;
                } else {
                    FeatureFlags.customLikeAnimation = true;
                    FeatureFlags.likeAnimation = idx == 2 ? LikeAnimationHook.RANDOM : styles[idx - 3];
                }
                SettingsManager.saveAllFlags();
                for (int k = 0; k < n; k++) {
                    if (k != idx && cells[k].selected) cells[k].rest();   // the old choice stops and holds its still frame
                    cells[k].setSelected(k == idx);
                }
                if (idx == 1 && live(ctx)) cells[1].pop(main);
                if (idx >= 2 && previews) cells[idx].play(main, live(ctx));
                if (onChanged != null) onChanged.run();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i % columns > 0) clp.setMarginStart(dlg.dp(8));
            row.addView(c.root, clp);
        }
        // Keep the last row's cards the same width as the others.
        for (int i = n % columns == 0 ? columns : n % columns; i < columns && row != null; i++) {
            View pad = new View(ctx);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, 1, 1);
            plp.setMarginStart(dlg.dp(8));
            row.addView(pad, plp);
        }
        int current = current(styles);
        for (int k = 0; k < n; k++) cells[k].setSelected(k == current);
        // Only the chosen card moves; the others hold a still frame and play once when tapped.
        // Instagram's own is its plain heart popping.
        if (live(ctx)) {
            if (current == 1) cells[1].pop(main);
            else if (current >= 2 && previews) {
                Cell c = cells[current];
                main.postDelayed(() -> c.play(main, true), 350L);
            }
        }

        dlg.title(I18n.t(ctx, R.string.feed_like_anim))
                .message(I18n.t(ctx, R.string.feed_like_anim_sub))
                .view(grid)
                .onDismiss(() -> main.removeCallbacksAndMessages(null));
        dlg.primary(I18n.t(ctx, R.string.menu_health_sheet_done), null);
        dlg.show();
    }

    /** Previews move unless animations are off or battery saver is on. */
    static boolean live(Context ctx) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return false;
        android.os.PowerManager pm = (android.os.PowerManager) ctx.getApplicationContext().getSystemService(Context.POWER_SERVICE);
        return pm == null || !pm.isPowerSaveMode();
    }

    /** The grid index of the saved choice: 0 Your own, 1 Instagram's, 2 Random, then the styles. */
    private static int current(String[] styles) {
        if (FeatureFlags.likeFollowsCharacters) return 0;
        if (!FeatureFlags.customLikeAnimation) return 1;
        String v = FeatureFlags.likeAnimation;
        if (v == null || v.isEmpty() || LikeAnimationHook.RANDOM.equals(v)) return 2;
        for (int i = 0; i < styles.length; i++) if (styles[i].equals(v)) return i + 3;
        return 1;
    }

    /** Still pictures of Instagram's animations by style (each about 40 KB). */
    private static final android.util.LruCache<String, android.graphics.Bitmap> STILLS = new android.util.LruCache<>(64);

    /** One card: a preview box on top, the name under it. */
    private static final class Cell {
        final IeDialog dlg;
        final String style;
        final LinearLayout root;
        final ImageView image;
        final TextView name;
        boolean selected;
        /** Bumped on each play so an older play's check stops. */
        int playId;
        /** Random's card: the animations it picks from, a new one each time it plays. */
        String[] pool;

        Cell(IeDialog dlg, String label, String style) {
            this.dlg = dlg;
            this.style = style;
            Context ctx = dlg.ctx;
            root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            root.setPadding(dlg.dp(6), dlg.dp(8), dlg.dp(6), dlg.dp(10));
            root.setClickable(true);
            root.setFocusable(true);
            root.setContentDescription(label);

            image = new ImageView(ctx);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dlg.dp(72)));

            name = new TextView(ctx);
            name.setText(label);
            name.setTextSize(12.5f);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dlg.dp(6);
            root.addView(name, nlp);

            root.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName(android.widget.RadioButton.class.getName());
                    info.setCheckable(true);
                    info.setChecked(selected);
                }
            });
        }

        /** A module icon in the preview box, tinted like the text. */
        void icon(int res) {
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            image.setPadding(dlg.dp(18), dlg.dp(18), dlg.dp(18), dlg.dp(18));
            Drawable d = DialogUtils.moduleIcon(res, dlg.sub);
            image.setImageDrawable(d);
            image.setImageTintList(null);
        }

        /** Instagram's players this card has shown, made once each (Random's card shows several). */
        final java.util.Map<String, LikeAnimationHook.Player> players = new java.util.HashMap<>();

        LikeAnimationHook.Player playerOf(String which) {
            LikeAnimationHook.Player pl = players.get(which);
            if (pl == null && !players.containsKey(which)) {
                pl = LikeAnimationHook.player(dlg.ctx, which);
                players.put(which, pl);
            }
            return pl;
        }

        void show(Drawable d) {
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setPadding(0, 0, 0, 0);
            if (image.getDrawable() != d) image.setImageDrawable(d);
            else if (d.getCallback() != image) d.setCallback(image);   // Instagram's hidden player took its redraws back
        }

        /**
         * Instagram's animation, held still, as a small picture: a held animation still redraws all
         * its vector shapes every frame the sheet scrolls, a picture is one texture. Kept per style,
         * so opening the picker again doesn't make the players again. False when it can't be made.
         */
        boolean still() {
            android.graphics.Bitmap b = STILLS.get(style);
            if (b != null) {
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                image.setPadding(0, 0, 0, 0);
                image.setImageBitmap(b);
                return true;
            }
            LikeAnimationHook.Player pl = playerOf(style);
            if (pl == null) return false;
            LikeAnimationHook.hold(pl);
            show(pl.drawable);
            // Instagram loads the animation in the background: take the picture once it shows something.
            int id = playId;
            snapLater(pl.drawable, id, 0);
            return true;
        }

        private void snapLater(Drawable d, int id, int tries) {
            image.postDelayed(() -> {
                if (id != playId || image.getDrawable() != d || !image.isAttachedToWindow()) return;
                android.graphics.Bitmap b = snapshot(d, dlg.dp(72));
                if (b != null && !blank(b)) {
                    STILLS.put(style, b);
                    image.setImageBitmap(b);
                } else if (tries < 8) {
                    snapLater(d, id, tries + 1);
                }
            }, 500L + 150L * tries);
        }

        /** Whether a picture has nothing drawn (the animation not loaded yet). */
        static boolean blank(android.graphics.Bitmap b) {
            int w = b.getWidth(), h = b.getHeight();
            int[] row = new int[w];
            for (int y = 0; y < h; y += 3) {
                b.getPixels(row, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x += 3) if ((row[x] >>> 24) > 16) return false;
            }
            return true;
        }

        /** One frame of {@code d}, fitted into a square of {@code size} px, or null. */
        static android.graphics.Bitmap snapshot(Drawable d, int size) {
            int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) iw = ih = size;
            float k = Math.min(size / (float) iw, size / (float) ih);
            int w = Math.max(1, Math.round(iw * k)), h = Math.max(1, Math.round(ih * k));
            final int fw = iw, fh = ih;
            return ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine.withBypass(() -> {
                try {
                    android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas c = new android.graphics.Canvas(b);
                    android.graphics.Rect old = new android.graphics.Rect(d.getBounds());
                    c.scale(w / (float) fw, h / (float) fh);
                    d.setBounds(0, 0, fw, fh);
                    d.draw(c);
                    d.setBounds(old);
                    return b;
                } catch (Throwable t) {
                    return null;
                }
            });
        }

        /** Whether the card is on screen (the sheet scrolls). */
        boolean onScreen() {
            return image.isAttachedToWindow() && image.isShown() && image.getGlobalVisibleRect(new android.graphics.Rect());
        }

        /** Stops this card's loop: its play or pop check ends, the still frame stays. */
        void rest() {
            playId++;
            image.animate().cancel();
            image.setScaleX(1f);
            image.setScaleY(1f);
            try {
                if (pool != null) icon(R.drawable.ic_ui_sparkle);
                else if (style != null && !still()) icon(R.drawable.ic_ui_heart);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "picker: " + t);
            }
        }

        /** Instagram's own heart: pops up and settles, again and again, while it is the chosen card. */
        void pop(Handler main) {
            final int id = ++playId;
            main.postDelayed(new Runnable() {
                @Override public void run() {
                    if (id != playId || !selected || !image.isAttachedToWindow()) return;
                    if (onScreen()) {
                        image.setScaleX(0.6f);
                        image.setScaleY(0.6f);
                        image.animate().scaleX(1.15f).scaleY(1.15f).setDuration(180)
                                .withEndAction(() -> image.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
                    }
                    main.postDelayed(this, 1800);
                }
            }, 600);
        }

        /** How long a card's animation plays when it moves it through its frames itself. */
        static final long PLAY_MS = 1400;

        /** Plays the animation once, then goes back to the still frame; {@code loop} plays it again while on screen. */
        void play(Handler main, boolean loop) {
            if (loop && !selected) return;                         // only the chosen card loops
            if (loop && !onScreen()) {                             // scrolled away: look again in a moment
                final int wait = playId;
                if (image.isAttachedToWindow()) main.postDelayed(() -> { if (wait == playId) play(main, true); }, 1200);
                return;
            }
            String which = style != null ? style : pool != null && pool.length > 0
                    ? pool[(int) (Math.random() * pool.length)] : null;
            if (which == null) return;
            LikeAnimationHook.Player pl = playerOf(which);
            if (pl == null) return;
            if (LikeAnimationHook.seek(pl, 0f)) {
                // Moves the kept player through its frames: Instagram's own play didn't move a
                // player that isn't on screen, so the cards stayed on their still frame.
                show(pl.drawable);
                final int id = ++playId;
                android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);
                a.setDuration(PLAY_MS);
                a.setInterpolator(new android.view.animation.LinearInterpolator());
                a.addUpdateListener(an -> {
                    if (id != playId || !image.isAttachedToWindow()) {
                        an.cancel();
                        return;
                    }
                    LikeAnimationHook.seek(pl, (Float) an.getAnimatedValue());
                    pl.drawable.invalidateSelf();
                });
                a.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator an) {
                        if (id != playId || !image.isAttachedToWindow()) return;
                        try {
                            if (style == null) icon(R.drawable.ic_ui_sparkle);
                            else if (!still()) icon(R.drawable.ic_ui_heart);
                        } catch (Throwable t) {
                            ModuleLog.error(TAG + "picker: " + t);
                        }
                        if (loop) main.postDelayed(() -> play(main, true), 900);
                    }
                });
                a.start();
                return;
            }
            Drawable d = pl.drawable;
            LikeAnimationHook.play(pl);
            show(d);
            final int id = ++playId;
            final long started = SystemClock.uptimeMillis();
            final boolean[] seenPlaying = {false};
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (id != playId || !image.isAttachedToWindow()) return;
                    long elapsed = SystemClock.uptimeMillis() - started;
                    Boolean playing = LikeAnimationHook.isPlaying(d);
                    if (Boolean.TRUE.equals(playing)) seenPlaying[0] = true;
                    boolean done = playing == null ? elapsed >= 3000
                            : (seenPlaying[0] && !playing) || elapsed >= 8000;
                    if (!done) {
                        main.postDelayed(this, 200);
                        return;
                    }
                    try {
                        if (style == null) icon(R.drawable.ic_ui_sparkle);
                        else if (!still()) icon(R.drawable.ic_ui_heart);
                    } catch (Throwable t) {
                        ModuleLog.error(TAG + "picker: " + t);
                    }
                    if (loop && id == playId && selected && image.isAttachedToWindow())
                        main.postDelayed(() -> { if (id == playId) play(main, true); }, 900);
                }
            }, 300);
        }

        void setSelected(boolean on) {
            selected = on;
            ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine.withBypass(() -> {
                GradientDrawable g = dlg.cardBg();
                if (on) {
                    g.setColor(blend(dlg.field, dlg.accent, dlg.dark ? 0.18f : 0.12f));
                    g.setStroke(Math.max(1, dlg.dp(2)), dlg.accent);
                }
                root.setBackground(g);
                name.setTextColor(on ? dlg.accent : dlg.text);
                name.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            });
        }
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    /** The current choice, for the menu row. */
    public static String label(Context context) {
        if (!FeatureFlags.customLikeAnimation) return I18n.t(context, R.string.feed_like_anim_default);
        String v = FeatureFlags.likeAnimation;
        if (v == null || v.isEmpty() || LikeAnimationHook.RANDOM.equals(v)) {
            return I18n.t(context, R.string.feed_like_anim_random);
        }
        return name(context, v);
    }

    /**
     * A readable name for one of Instagram's animations. Most are named after the artist who made
     * them (RINGS_LIKE_LAUFEY: Laufey) or a campaign (ANYWAY_LIKE_ACTIVATION: Anyway), so
     * the name is kept as written, not translated.
     */
    public static String name(Context context, String style) {
        if ("RINGS_LIKE_DJAG".equals(style)) return "DJ AG";
        String s = style.replace("RINGS_LIKE_", "").replace("_LIKE_ACTIVATION", "");
        StringBuilder sb = new StringBuilder();
        for (String w : s.split("_")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.charAt(0)).append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }
}
