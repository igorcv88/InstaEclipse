package ps.reso.instaeclipse.ui.seekbar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

import ps.reso.instaeclipse.mods.extras.ChatBackdropHook;
import ps.reso.instaeclipse.mods.extras.VoiceWaveHook;

/**
 * A live preview of one place the Characters drive, drawn with the same code Instagram's copy
 * uses: the feed video bar, pull to refresh, the double-tap like, the story bar, the story rings,
 * the voice recording wave, the chat background and the typing dots. Only the scenery around it (a post, a list,
 * a few bubbles) is made up. It plays by itself; a double-tap on the like preview likes again.
 */
public final class PlacePreviewView extends View {

    public static final int REELS = 0, FEED = 1, REFRESH = 2, LIKE = 3, STORY = 4, CHAT = 5, RING = 6, VOICE = 7, TYPING = 8;

    private static final float[][] AVATARS = {{0.93f, 0.55f, 0.45f}, {0.45f, 0.62f, 0.93f}, {0.55f, 0.80f, 0.55f}, {0.85f, 0.62f, 0.90f}};

    private final int place, style;
    private final float dp;
    private final boolean dark;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final long born = SystemClock.uptimeMillis();
    private SeekBarArt bar;
    private StoryBarArt story;
    private RingArt[] rings;
    private TypingArt typing;
    private LikeBurst burst;
    private float burstX = Float.NaN, burstY;
    private long nextLike, lastTap;
    private final List<RectF> filled = new ArrayList<>();
    private final RectF[] played = {new RectF(), new RectF(), new RectF()};
    /** The story bar's or typing dots' look (StoryBarArt.LOOK_*); Instagram's own draws like no design. */
    private int look;
    private float[] wave;
    private long waveAt;
    private int waveSeed = 7;
    private ChatBackdropHook.Backdrop backdrop;
    private long nextSend;

    private PlacePreviewView(Context ctx, int place, int style, boolean dark) {
        super(ctx);
        this.place = place;
        this.style = style;
        this.dark = dark;
        dp = ctx.getResources().getDisplayMetrics().density;
        if (place == FEED || place == REFRESH) bar = new SeekBarArt(style);
        android.content.SharedPreferences prefs = ps.reso.instaeclipse.utils.core.CompanionPrefs.get(ctx);
        if (place == STORY) look = SeekBarStudioActivity.lookOf(prefs, "storyBarLook");
        if (place == TYPING) look = SeekBarStudioActivity.lookOf(prefs, "typingLook");
        if (place == STORY && style > 0) story = new StoryBarArt(style);
        if (story != null) story.look(look);
        if (place == RING && style > 0) {
            rings = new RingArt[4];
            for (int i = 0; i < rings.length; i++) rings[i] = new RingArt(style, 9173 * (i + 1));
        }
        if (place == TYPING && style > 0) typing = new TypingArt(style);
        if (typing != null) typing.look(look);
        nextLike = born + 500;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** The preview for {@code place} in design {@code style}; the chat one comes with its moving background. */
    public static View make(Context ctx, int place, int style, boolean dark) {
        if (place == REELS && style > 0) return new SeekBarPreviewView(ctx, style);
        PlacePreviewView v = new PlacePreviewView(ctx, place, style, dark);
        if (place != CHAT) return v;
        FrameLayout stage = new FrameLayout(ctx);
        ChatBackdropHook.Backdrop back = new ChatBackdropHook.Backdrop(ctx);
        back.restyle(style);
        v.backdrop = back;
        stage.addView(back, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        stage.addView(v, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return stage;
    }

    /**
     * Gets the programs a grid of {@code place} cards needs ready on a background thread, in grid
     * order, so building or scrolling the grid never waits for a compile on the main thread.
     */
    public static void warm(int place, int[] styles) {
        if (android.os.Build.VERSION.SDK_INT >= 33) warm33(place, styles);
    }

    @androidx.annotation.RequiresApi(33)
    private static void warm33(int place, int[] styles) {
        switch (place) {
            case REELS: case FEED: case REFRESH: case TYPING:
                SeekBarArt.warm(styles, null);
                break;
            case RING:
                SeekBarGpu.background(() -> {
                    for (int st : styles) {
                        if (st > 0 && SceneGpu.hasRing(st)) SceneGpu.ring(st);
                    }
                });
                break;
            case LIKE:
                SeekBarGpu.background(() -> {
                    for (int st : styles) {
                        if (LikeGpu.has(st)) LikeGpu.of(st);
                    }
                });
                break;
            case CHAT:
                for (int st : styles) {
                    if (st > 0 && SceneGpu.hasChat(st)) SceneGpu.compileChat(st, () -> {});
                }
                break;
            default:
                break;
        }
    }

    /**
     * Whether a live preview of {@code style} in {@code place} can draw at once; if not, its
     * program is compiled now, ahead of the grid's queue, and the card keeps its still meanwhile.
     */
    public static boolean readyOrHurry(int place, int style) {
        if (android.os.Build.VERSION.SDK_INT < 33 || style <= 0) return true;
        switch (place) {
            case REELS: case FEED: case REFRESH: case TYPING:
                if (style == CustomCharacter.STYLE || style > SeekBarArt.COUNT || SeekBarArt.gone(style) || SeekBarGpu.ready(style)) return true;
                SeekBarArt.urgent(style);
                return false;
            case CHAT:
                if (!SceneGpu.hasChat(style) || SceneGpu.chatIfReady(style) != null) return true;
                SceneGpu.compileChat(style, () -> {});
                return false;
            default:
                return true;
        }
    }

    /** The stage colour behind a place (dark for media, the page's own for app screens). */
    public static int stage(int place, boolean dark) {
        switch (place) {
            case REELS: case STORY: case FEED: case LIKE: return 0xFF23262B;
            default: return dark ? 0xFF1C1B1F : 0xFFF4F1F2;
        }
    }

    /** For a still picture: the moment of the loop to draw (ms after the start), or -1 to run live. */
    private long frozen = -1;

    /** Draws this one moment from now on and never asks for a next frame (a card's still picture). */
    public static void freeze(View preview, long atMs) {
        if (preview instanceof PlacePreviewView p) p.frozen = atMs;
        else if (preview instanceof SeekBarPreviewView b) b.freeze(atMs);
        else if (preview instanceof android.view.ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) freeze(g.getChildAt(i), atMs);
        }
        if (preview instanceof PlacePreviewView p && p.backdrop != null) p.backdrop.stillFrame();
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = frozen >= 0 ? born + frozen : SystemClock.uptimeMillis();
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        switch (place) {
            case REELS: drawReels(c, w, h, now); break;
            case FEED: drawFeed(c, w, h, now); break;
            case REFRESH: drawRefresh(c, w, h, now); break;
            case LIKE: drawLike(c, w, h, now); break;
            case STORY: drawStory(c, w, h, now); break;
            case CHAT: drawChat(c, w, h, now); return;          // the backdrop moves by itself, the bubbles stay still
            case RING: drawRings(c, w, h, now); break;
            case VOICE: drawVoice(c, w, h, now); break;
            case TYPING: drawTyping(c, w, h, now); break;
            default: break;
        }
        if (frozen < 0 && live(this)) next(this);
    }

    private static final android.graphics.Rect SEEN = new android.graphics.Rect();
    private static android.os.PowerManager power;

    /**
     * Whether a preview should draw its next frame: on screen, animations on and battery saver off.
     * A preview scrolled out of sight stops; the screen holding it invalidates it when it scrolls back.
     */
    public static boolean live(View v) {
        if (resting(v)) return false;
        if (!v.isShown() || !v.getGlobalVisibleRect(SEEN) || !android.animation.ValueAnimator.areAnimatorsEnabled()) return false;
        if (power == null) power = (android.os.PowerManager) v.getContext().getApplicationContext().getSystemService(Context.POWER_SERVICE);
        return power == null || !power.isPowerSaveMode();
    }

    /** Tag of a picker card: only the selected card's preview animates, the others hold one still frame. */
    public static final Object PICKER_CARD = new Object();

    /** Whether a preview sits in a picker card that isn't the selected one. */
    public static boolean resting(View v) {
        android.view.ViewParent p = v.getParent();
        for (int i = 0; i < 4 && p instanceof View pv; i++, p = pv.getParent()) {
            if (pv.getTag() == PICKER_CARD) return !pv.isSelected();
        }
        return false;
    }

    /** Previews waiting for the shared tick: they drew a frame and want the next one. */
    private static final java.util.Set<View> TICK = new java.util.LinkedHashSet<>();
    private static boolean ticking;
    private static long lastTick, scrolledAt;

    /**
     * The next frame, from one shared tick so every card on screen draws in the same frame:
     * 60 fps for a few previews, 24 fps for a grid of them (each card runs a full shader, and a
     * screen of them at 30 fps or more is more than the GPU of a mid phone can draw). While the
     * page scrolls, the previews hold still so the scroll only moves finished pictures.
     */
    public static void next(View v) {
        TICK.add(v);
        if (!ticking) {
            ticking = true;
            android.view.Choreographer.getInstance().postFrameCallback(TICKER);
        }
    }

    /** Whether a preview (or the stage holding it) is waiting for the shared tick. */
    public static boolean waiting(View v) {
        if (TICK.contains(v)) return true;
        if (v instanceof android.view.ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) if (TICK.contains(g.getChildAt(i))) return true;
        }
        return false;
    }

    /** The page holding previews scrolled: they pause until it has rested a moment. */
    public static void scrolled() {
        scrolledAt = SystemClock.uptimeMillis();
    }

    private static final android.view.Choreographer.FrameCallback TICKER = new android.view.Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameNanos) {
            long ms = frameNanos / 1_000_000L, now = SystemClock.uptimeMillis();
            long gap = TICK.size() > 4 ? 40L : 14L;
            if (ms - lastTick < gap || now - scrolledAt < 160L) {
                android.view.Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            lastTick = ms;
            ticking = false;
            View[] due = TICK.toArray(new View[0]);
            TICK.clear();
            for (View v : due) v.invalidate();
        }
    };

    /** Instagram's own thin bar with its round thumb (the look with no design). */
    private void stockBar(Canvas c, float l, float r, float cy, float prog, boolean grabbed) {
        float th = (grabbed ? 4f : 2f) * dp;
        line(c, l, cy - th / 2f, r, th, 0x4DFFFFFF);
        float x = l + (r - l) * prog;
        line(c, l, cy - th / 2f, x, th, 0xFFFFFFFF);
        fill.setColor(0xFFFFFFFF);
        c.drawCircle(x, cy, (grabbed ? 7f : 5f) * dp, fill);
    }

    /** A reel with Instagram's bar: no design, as Instagram draws it. */
    private void drawReels(Canvas c, int w, int h, long now) {
        float ph = (now - born) % 9000L / 9000f;
        stockBar(c, 18f * dp, w - 18f * dp, h * 0.70f, 0.08f + 0.92f * ph, ph > 0.33f && ph < 0.55f);
    }

    /** Instagram's heart: pops up, settles and fades. */
    private void stockHeart(Canvas c, float cx, float cy, float size, float k) {
        float s = k < 0.18f ? k / 0.18f * 1.2f : k < 0.3f ? 1.2f - (k - 0.18f) / 0.12f * 0.2f : 1f;
        int alpha = k < 0.7f ? 255 : (int) (255 * Math.max(0f, 1f - (k - 0.7f) / 0.3f));
        android.graphics.Path heart = new android.graphics.Path();
        float r = size * s / 2f;
        heart.moveTo(cx, cy + r * 0.9f);
        heart.cubicTo(cx - r * 1.6f, cy - r * 0.1f, cx - r * 0.7f, cy - r * 1.3f, cx, cy - r * 0.45f);
        heart.cubicTo(cx + r * 0.7f, cy - r * 1.3f, cx + r * 1.6f, cy - r * 0.1f, cx, cy + r * 0.9f);
        fill.setShader(null);
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha(alpha);
        c.drawPath(heart, fill);
        fill.setAlpha(255);
    }

    private int ink(int alpha) {
        return (dark ? 0x00FFFFFF : 0x00000000) | (alpha << 24);
    }

    private void line(Canvas c, float l, float t, float r, float hgt, int color) {
        fill.setShader(null);
        fill.setColor(color);
        rect.set(l, t, r, t + hgt);
        c.drawRoundRect(rect, hgt / 2f, hgt / 2f, fill);
    }

    /** A video post: the design on our feed seek bar at the bottom of the video, as on the feed. */
    private void drawFeed(Canvas c, int w, int h, long now) {
        float pad = 12f * dp;
        fill.setColor(0x33FFFFFF);
        c.drawCircle(pad + 12f * dp, pad + 12f * dp, 12f * dp, fill);
        line(c, pad + 32f * dp, pad + 8f * dp, pad + 120f * dp, 8f * dp, 0x55FFFFFF);
        float top = pad * 2f + 24f * dp;
        rect.set(0f, top, w, h);
        fill.setShader(new android.graphics.LinearGradient(0f, top, w, h, 0xFF3A4D63, 0xFF6B4A5E, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(rect, fill);
        fill.setShader(null);
        // The same numbers as the feed bar: smaller characters, the track 14dp above the bar's bottom.
        float u = dp * 1.4f * (bar.below() >= 8f ? 0.5f : 0.6f);
        float cy = Math.min(h - 14f * dp, h - bar.below() * u);
        float prog = (now - born) % 12000L / 12000f;
        if (style == 0) {
            stockBar(c, pad + 4f * dp, w - pad - 4f * dp, h - 14f * dp, prog, false);
            return;
        }
        bar.tint(null);
        bar.draw(c, pad + 4f * dp, w - pad - 4f * dp, cy, prog, false, u, now);
    }

    /** A list pulled down and let go, with the character drawn the way the refresh hook does. */
    private void drawRefresh(Canvas c, int w, int h, long now) {
        long t = (now - born) % 4200L;
        float distance = 64f * dp, pull;
        boolean refreshing = false;
        if (t < 1100) {
            float k = t / 1100f;
            pull = 1.2f * (1f - (1f - k) * (1f - k));
        } else if (t < 1300) {
            pull = 1.2f - 0.2f * (t - 1100) / 200f;
        } else if (t < 3100) {
            pull = 1f;
            refreshing = true;
        } else if (t < 3500) {
            float k = (t - 3100) / 400f;
            pull = 1f - k * k;
        } else {
            pull = 0f;
        }
        float open = pull * distance;
        if (pull > 0f && style == 0) {                      // Instagram's spinner
            float r = 11f * dp, cx = w / 2f, cy = open / 2f;
            fill.setShader(null);
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(2.5f * dp);
            fill.setStrokeCap(Paint.Cap.ROUND);
            fill.setColor(ink(0xB0));
            rect.set(cx - r, cy - r, cx + r, cy + r);
            float start = refreshing ? (now % 900L) / 900f * 360f : -90f;
            c.drawArc(rect, start, refreshing ? 270f : 300f * Math.min(pull, 1f), false, fill);
            fill.setStyle(Paint.Style.FILL);
        } else if (pull > 0f) {
            float u = Math.min(dp * 1.15f, distance / 44f);
            float below = bar.below() * u, above = 30f * u;
            float grow = Math.min(pull, 1f);
            float half = w * (0.18f + 0.24f * grow);
            float mid = w / 2f;
            float sy = Math.max(0.55f, Math.min(1.45f, open / distance));
            float cy = Math.min((open + above - below) / 2f, open - below * sy);
            float prog = refreshing ? ((t - 1300) % 1400L) / 1400f : grow;
            int n = c.save();
            c.clipRect(0f, 0f, w, open + 1f);
            c.scale(1f, sy, mid, cy);
            bar.tint(null);
            bar.draw(c, mid - half, mid + half, cy, prog, refreshing, u, now);
            c.restoreToCount(n);
        }
        // The list itself, a few placeholder rows.
        c.save();
        c.translate(0f, open);
        float pad = 16f * dp;
        for (int i = 0; i < 4; i++) {
            float y = pad + i * 52f * dp;
            fill.setShader(null);
            fill.setColor(ink(28));
            c.drawCircle(pad + 18f * dp, y + 18f * dp, 18f * dp, fill);
            line(c, pad + 48f * dp, y + 8f * dp, w * (0.55f + 0.1f * (i % 2)), 9f * dp, ink(40));
            line(c, pad + 48f * dp, y + 24f * dp, w * (0.75f - 0.1f * (i % 3)), 8f * dp, ink(22));
        }
        c.restore();
    }

    /** A post that gets double-tapped every few seconds; a double-tap of yours likes it too. */
    private void drawLike(Canvas c, int w, int h, long now) {
        fill.setShader(new android.graphics.LinearGradient(0f, 0f, w, h, 0xFF2E5A57, 0xFF5B4B72, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, fill);
        fill.setShader(null);
        if (style == 0) {
            long t = (now - born) % 2600L;
            if (t < 1000L) stockHeart(c, w / 2f, h / 2f, Math.min(h * 0.45f, 90f * dp), t / 1000f);
            return;
        }
        if (burst == null && now >= nextLike) {
            burst = LikeBurst.of(style, now, getContext());
            burstX = w / 2f;
            burstY = h / 2f;
        }
        if (burst != null && !burst.draw(c, burstX, burstY, Math.min(h * 0.5f, 96f * dp), now)) {
            burst = null;
            nextLike = now + 1600;
        }
    }

    /** Three story segments filling one after another, the design on the played parts. */
    private void drawStory(Canvas c, int w, int h, long now) {
        float pad = 8f * dp, gap = 4f * dp, top = 12f * dp, th = 2.5f * dp;
        int parts = 3;
        float seg = (w - 2 * pad - gap * (parts - 1)) / parts;
        float p = (now - born) % 15000L / 5000f;               // 0..3 across the three segments
        filled.clear();
        float headX = Float.NaN, headY = top + th / 2f;
        fill.setShader(null);
        for (int i = 0; i < parts; i++) {
            float l = pad + i * (seg + gap);
            fill.setColor(0x59FFFFFF);
            rect.set(l, top, l + seg, top + th);
            c.drawRoundRect(rect, th / 2f, th / 2f, fill);
            float k = Math.max(0f, Math.min(1f, p - i));
            if (k > 0f) {
                played[i].set(l, top, l + seg * k, top + th);
                filled.add(played[i]);
            }
            if (k > 0f && k < 1f) headX = l + seg * k;
        }
        float t = android.animation.ValueAnimator.areAnimatorsEnabled() ? now / 1000f : 0f;
        if (style == 0 || look == StoryBarArt.LOOK_PLAIN) for (RectF f : filled) {
            fill.setColor(0xFFFFFFFF);
            c.drawRoundRect(f, th / 2f, th / 2f, fill);
        }
        else story.draw(c, filled, th / 2f, pad, w - pad, headX, headY, 1, dp, t);
        // The poster's name under the bar.
        fill.setColor(0x40FFFFFF);
        c.drawCircle(pad + 14f * dp, top + 28f * dp, 14f * dp, fill);
        line(c, pad + 36f * dp, top + 23f * dp, pad + 120f * dp, 9f * dp, 0x66FFFFFF);
    }

    /** A row of unseen story rings, each with its own moving ring. */
    private void drawRings(Canvas c, int w, int h, long now) {
        int n = 4;
        float cell = w / (float) n, r = Math.min(30f * dp, cell * 0.4f), stroke = 2.5f * dp, cy = (h - 18f * dp) / 2f;
        boolean moving = android.animation.ValueAnimator.areAnimatorsEnabled();
        for (int i = 0; i < n; i++) {
            float cx = cell * (i + 0.5f);
            float[] a = AVATARS[i];
            fill.setShader(null);
            fill.setColor(android.graphics.Color.rgb((int) (a[0] * 200), (int) (a[1] * 200), (int) (a[2] * 200)));
            c.drawCircle(cx, cy, r - 2.5f * stroke, fill);
            rect.set(cx - r + stroke / 2f, cy - r + stroke / 2f, cx + r - stroke / 2f, cy + r - stroke / 2f);
            if (style == 0) stockRing(c, rect, stroke);
            else if (!rings[i].scene() || !rings[i].drawScene(c, cx, cy, r - stroke / 2f, stroke, r - 2.5f * stroke,
                    moving ? now : 0L, dark)) rings[i].draw(c, rect, stroke, moving ? now : 0L, moving);
            line(c, cx - r * 0.7f, cy + r + 10f * dp, cx + r * 0.7f, 8f * dp, ink(40));
        }
    }

    private android.graphics.SweepGradient igRing;

    /** Instagram's unseen ring: its yellow to purple gradient. */
    private void stockRing(Canvas c, RectF r, float stroke) {
        if (igRing == null) igRing = new android.graphics.SweepGradient(0f, 0f,
                new int[]{0xFFFEDA75, 0xFFFA7E1E, 0xFFD62976, 0xFF962FBF, 0xFF4F5BD5, 0xFFFEDA75}, null);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setRotate(135f);
        m.postTranslate(r.centerX(), r.centerY());
        igRing.setLocalMatrix(m);
        fill.setShader(igRing);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(stroke);
        c.drawOval(r, fill);
        fill.setStyle(Paint.Style.FILL);
        fill.setShader(null);
    }

    /** The recording bar: the wave grows as you speak and the pearl rides the newest bar. */
    /** A chat: one message from them, then their typing bubble with the dots drawn as the hook draws them. */
    private void drawTyping(Canvas c, int w, int h, long now) {
        float pad = 14f * dp, av = 28f * dp;
        int bubble = dark ? 0xFF2B2930 : 0xFFE9E6EA;
        fill.setShader(null);
        // Their earlier message.
        float top = pad;
        fill.setColor(ink(0x33));
        c.drawCircle(pad + av / 2f, top + 18f * dp, av / 2f, fill);
        fill.setColor(bubble);
        rect.set(pad + av + 8f * dp, top, Math.min(pad + av + 8f * dp + 150f * dp, w - pad), top + 36f * dp);
        c.drawRoundRect(rect, 18f * dp, 18f * dp, fill);
        line(c, rect.left + 14f * dp, rect.centerY() - 3f * dp, rect.right - 22f * dp, 6f * dp, ink(0x44));
        // The typing bubble.
        float bw = (TypingArt.WIDTH_DP + 20f) * dp, bh = (TypingArt.HEIGHT_DP + 6f) * dp, bt = h - pad - bh;
        fill.setColor(ink(0x33));
        c.drawCircle(pad + av / 2f, bt + bh - av / 2f, av / 2f, fill);
        fill.setColor(bubble);
        rect.set(pad + av + 8f * dp, bt, pad + av + 8f * dp + bw, bt + bh);
        c.drawRoundRect(rect, bh / 2f, bh / 2f, fill);
        int n = c.save();
        c.translate(rect.left + 10f * dp, bt + 3f * dp);
        if (style == 0 || look == StoryBarArt.LOOK_PLAIN) {  // Instagram's grey dots, brightening one after another
            for (int i = 0; i < 3; i++) {
                float k = ((now + 1200L - i * 200L) % 1200L) / 1200f;
                fill.setColor(ink(k < 0.5f ? (int) (0x55 + 0x70 * Math.sin(k * 2f * Math.PI)) : 0x55));
                c.drawCircle(TypingArt.WIDTH_DP * dp / 2f + (i - 1) * 10f * dp, TypingArt.HEIGHT_DP * dp - 9f * dp, 3.8f * dp, fill);
            }
        } else typing.draw(c, TypingArt.WIDTH_DP * dp, TypingArt.HEIGHT_DP * dp, dp, android.animation.ValueAnimator.areAnimatorsEnabled() ? now : 0L);
        c.restoreToCount(n);
    }

    private void drawVoice(Canvas c, int w, int h, long now) {
        float pad = 12f * dp, pillH = 48f * dp, top = (h - pillH) / 2f;
        fill.setShader(null);
        fill.setColor(dark ? 0xFF2B2930 : 0xFFFFFFFF);
        rect.set(pad, top, w - pad, top + pillH);
        c.drawRoundRect(rect, pillH / 2f, pillH / 2f, fill);
        fill.setColor(0xFFE5484D);
        c.drawCircle(pad + 24f * dp, top + pillH / 2f, 5f * dp, fill);
        float left = pad + 44f * dp, right = w - pad - 24f * dp, stride = 5f * dp;
        int max = Math.max(4, (int) ((right - left) / stride));
        int count = (int) Math.min(max, 4 + (now - born) % 9000L / 140L);
        if (wave == null || wave.length != count || now - waveAt > 140) {
            float[] next = new float[count];
            for (int i = 0; i < count; i++) {
                int s = (i * 7919 + waveSeed * 104729) & 0xFFFF;
                float v = 0.25f + 0.75f * Math.abs((float) Math.sin(s * 0.37f + i * 0.9f));
                next[i] = Math.max(1.5f * dp, v * 14f * dp);
            }
            if (count < 6) waveSeed++;
            wave = next;
            waveAt = now;
        }
        if (style == 0) {                                   // Instagram's plain bars
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeCap(Paint.Cap.ROUND);
            fill.setStrokeWidth(2.6f * dp);
            fill.setColor(dark ? 0x99FFFFFF : 0x99000000);
            float cy = top + pillH / 2f;
            for (int i = 0; i < wave.length; i++) c.drawLine(left + i * stride, cy - wave[i], left + i * stride, cy + wave[i], fill);
            fill.setStyle(Paint.Style.FILL);
            return;
        }
        VoiceWaveHook.preview(this, c, style, left, stride, top + pillH / 2f, wave, 2.6f * dp,
                dark ? 0x99FFFFFF : 0x99000000, Float.NaN);
    }

    /** A few bubbles over the moving background; every few seconds one is "sent" and the background waves. */
    private void drawChat(Canvas c, int w, int h, long now) {
        float pad = 12f * dp;
        float[][] msgs = {{0f, 0.55f}, {1f, 0.45f}, {0f, 0.35f}, {1f, 0.6f}};
        float y = pad;
        for (float[] m : msgs) {
            float bw = w * m[1], bh = 30f * dp;
            boolean mine = m[0] > 0f;
            fill.setShader(null);
            fill.setColor(mine ? 0xFF7B4DFF : (dark ? 0xFF2B2930 : 0xFFFFFFFF));
            float l = mine ? w - pad - bw : pad;
            rect.set(l, y, l + bw, y + bh);
            c.drawRoundRect(rect, bh / 2f, bh / 2f, fill);
            y += bh + 8f * dp;
        }
        if (backdrop != null && now >= nextSend) {
            if (nextSend != 0) backdrop.pulse();
            nextSend = now + 3600;
        }
        if (live(this)) postInvalidateDelayed(nextSend - now);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (place != LIKE) return super.onTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            long now = SystemClock.uptimeMillis();
            if (now - lastTap < 320) {
                burst = LikeBurst.of(style, now, getContext());
                burstX = e.getX();
                burstY = e.getY();
                lastTap = 0;
                invalidate();
            } else {
                lastTap = now;
            }
            performClick();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
