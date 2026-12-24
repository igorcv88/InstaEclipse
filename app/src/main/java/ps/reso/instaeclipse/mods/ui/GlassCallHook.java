package ps.reso.instaeclipse.mods.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass call screen (switch {@code glassCalls}, on by default, works only while another glass
 * switch is on): Instagram's audio and video call screens get the navigation bar's glass.
 *
 * <p>The call screen shows the camera or a moving gradient behind its controls, and a camera
 * SurfaceView can't go into a blur, so like the Reels buttons the glass is drawn, not sampled:
 * round {@link GlassLook#videoDrop} drops behind the control buttons, a frosted capsule behind
 * the control bar and the header, and the minimised call pill over Instagram gets a glass pill
 * that follows the app's light or dark look. Battery saver draws a flat glass with no glow or
 * shadow. Views get a wrapping background; the original is kept and put back when it's off.
 */
public final class GlassCallHook {
    static final String TAG = "(InstaEclipse | GlassCall) ";

    private static final Set<View> watchedRoots = Collections.newSetFromMap(new WeakHashMap<>());
    /** Views we gave a glass background, with the background they had before (may be null). */
    private static final Map<View, Drawable> originals = new WeakHashMap<>();
    /** Pill texts we recoloured for the dark glass, with the colours they had before. */
    private static final Map<android.widget.TextView, android.content.res.ColorStateList> pillTexts = new WeakHashMap<>();
    private static boolean loggedWatch;
    private static int attachLogs;

    private GlassCallHook() {}

    /** On while the switch is on and at least one other glass surface is on. */
    static boolean on() {
        return FeatureFlags.glassCalls && (FeatureFlags.glassTabBar || FeatureFlags.glassTopBar
                || FeatureFlags.glassSheets || FeatureFlags.glassChats || FeatureFlags.glassReelsButtons
                || FeatureFlags.glassExploreBar || FeatureFlags.glassProfileBar
                || FeatureFlags.glassStoryBar || FeatureFlags.glassMenus);
    }

    /** The minimised call: Instagram 460 shrinks the call screen into a picture-in-picture window. */
    static boolean pip(Activity a) {
        try {
            return a != null && android.os.Build.VERSION.SDK_INT >= 24 && a.isInPictureInPictureMode();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isCallActivity(Activity a) {
        return a != null && a.getClass().getName().contains("RtcCall");
    }

    public static void watchActivity(Activity a) {
        if (a == null || (!on() && originals.isEmpty())) return;
        try {
            View root = a.getWindow() == null ? null : a.getWindow().getDecorView();
            if (root == null) return;
            boolean call = isCallActivity(a);
            if (watchedRoots.add(root)) {
                Watcher w = new Watcher(root, call, a);
                root.getViewTreeObserver().addOnGlobalLayoutListener(w::onLayout);
                GlassLive.register(root, w::onChange);
                if (call && !loggedWatch) {
                    loggedWatch = true;
                    ModuleLog.line(TAG + "✅ watching the call screen (" + a.getClass().getName() + ")");
                }
            }
            if (on()) CallScan.scan(root, call, pip(a));
            else restoreAll();
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ watch: " + t);
        }
    }

    private static final class Watcher {
        private final WeakReference<View> rootRef;
        private final boolean call;
        private final WeakReference<Activity> act;
        private long last;
        private boolean pending;

        Watcher(View root, boolean call, Activity a) {
            rootRef = new WeakReference<>(root);
            act = new WeakReference<>(a);
            this.call = call;
        }

        void onLayout() {
            View root = rootRef.get();
            if (root == null) return;
            if (!on()) {
                if (!originals.isEmpty()) restoreAll();
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (now - last < 250) {
                // Layouts come in bursts while a call screen animates: one more pass after it.
                if (!pending) {
                    pending = true;
                    root.postDelayed(() -> { pending = false; onLayout(); }, 300);
                }
                return;
            }
            last = now;
            CallScan.scan(root, call, pip(act.get()));
        }

        void onChange() {
            View root = rootRef.get();
            if (root == null) return;
            if (!on()) { restoreAll(); return; }
            CallScan.scan(root, call, pip(act.get()));
            for (View v : new ArrayList<>(originals.keySet())) if (v != null) v.invalidate();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Backgrounds
    // ---------------------------------------------------------------------------------------------

    /** What a glass background draws. */
    enum Kind {
        /** A control button: {@link #DROP} or {@link #TINTED}, picked from what its own background shows. */
        BUTTON,
        /** A round drop behind a control button; the button's own grey disc goes. */
        DROP,
        /** A coloured button (end call, answer, decline): its colour stays, glass glow and rim on it. */
        TINTED,
        /** A frosted capsule behind a bar or the header over the call. */
        BAR,
        /** A capsule behind the caller's name and the call status in the header. */
        HEADER,
        /** The minimised call pill over Instagram: glass in the app's light or dark look. */
        PILL
    }

    static void attach(View v, Kind kind) {
        if (v == null) return;
        Drawable bg = v.getBackground();
        if (bg instanceof Glass g) {
            if (g.kind == kind) return;
            bg = g.getDrawable();
        }
        Drawable original = originals.containsKey(v) ? originals.get(v) : bg;
        // Instagram set a new background since: keep that one.
        if (bg != null && bg != original) original = bg;
        originals.put(v, original);
        v.setBackground(new Glass(v, original, kind));
        if (attachLogs < 12) {
            attachLogs++;
            ModuleLog.line(TAG + "glass " + kind + " on " + name(v) + " (" + v.getClass().getSimpleName()
                    + " " + v.getWidth() + "x" + v.getHeight() + ")");
        }
    }

    static boolean has(View v) {
        return v != null && v.getBackground() instanceof Glass;
    }

    /**
     * Instagram's pill text is dark for its own light pill; on the dark glass it would be dark on
     * dark, so in the dark look the texts go white, in the light look they keep their colour.
     */
    static void pillText(View v, boolean dark) {
        if (v instanceof android.widget.TextView tv) {
            if (dark) {
                if (!pillTexts.containsKey(tv)) pillTexts.put(tv, tv.getTextColors());
                if (tv.getCurrentTextColor() != 0xFFFFFFFF) tv.setTextColor(0xFFFFFFFF);
            } else if (pillTexts.containsKey(tv)) {
                android.content.res.ColorStateList o = pillTexts.remove(tv);
                if (o != null) tv.setTextColor(o);
            }
        } else if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) pillText(g.getChildAt(i), dark);
        }
    }

    static void restoreAll() {
        for (Map.Entry<android.widget.TextView, android.content.res.ColorStateList> e : new ArrayList<>(pillTexts.entrySet())) {
            if (e.getKey() != null && e.getValue() != null) e.getKey().setTextColor(e.getValue());
        }
        pillTexts.clear();
        for (Map.Entry<View, Drawable> e : new ArrayList<>(originals.entrySet())) {
            View v = e.getKey();
            if (v != null && v.getBackground() instanceof Glass) v.setBackground(e.getValue());
        }
        originals.clear();
    }

    static String name(View v) {
        if (v == null || v.getId() == View.NO_ID) return v == null ? "null" : v.getClass().getSimpleName();
        try { return v.getResources().getResourceEntryName(v.getId()); } catch (Throwable t) { return "?"; }
    }

    static boolean batterySaver(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean darkUi(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** The navigation bar's glass; with battery saver on, flat: no glow, shadow or lens band. */
    static GlassConfig.Params params(Context c) {
        GlassConfig.Params p = GlassConfig.resolve(GlassConfig.Surface.NAV_BAR);
        if (!batterySaver(c)) return p;
        GlassConfig.Params cached = saverParams;
        if (cached != null && saverBase == p) return cached;
        GlassConfig.Params.Builder b = new GlassConfig.Params.Builder(p);
        b.glassGlow = 0;
        b.shadow = 0;
        b.refraction = 0;
        cached = b.build();
        saverBase = p;
        saverParams = cached;
        return cached;
    }

    private static GlassConfig.Params saverBase, saverParams;

    /** Draws the glass, then (for coloured buttons) the original under the rim. */
    static final class Glass extends DrawableWrapper {
        final Kind kind;
        private final WeakReference<View> host;
        private final float density;
        private final RectF r = new RectF();

        Glass(View host, Drawable original, Kind kind) {
            super(original);
            this.host = new WeakReference<>(host);
            this.kind = kind;
            this.density = host.getResources().getDisplayMetrics().density;
        }

        @Override
        public void draw(Canvas c) {
            View v = host.get();
            Drawable orig = getDrawable();
            if (v == null || !on()) {
                if (orig != null) orig.draw(c);
                return;
            }
            try {
                int w = v.getWidth(), h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                GlassConfig.Params p = params(v.getContext());
                Kind k = kind == Kind.BUTTON ? sample(orig, w, h) : kind;
                switch (k) {
                    case DROP: {
                        float d = Math.min(w, h) - 2f * density;
                        if (d < 16f * density) { if (orig != null) orig.draw(c); return; }
                        r.set((w - d) / 2f, (h - d) / 2f, (w + d) / 2f, (h + d) / 2f);
                        GlassLook.videoDrop(c, r, density, p);
                        break;
                    }
                    case TINTED: {
                        if (orig != null) orig.draw(c);
                        float d = Math.min(w, h);
                        r.set((w - d) / 2f, (h - d) / 2f, (w + d) / 2f, (h + d) / 2f);
                        if (p.glassGlow > 0) GlassLook.glow(c, r, d / 2f, density, true, p);
                        if (p.edgeHighlight > 0) GlassLook.rim(c, r, d / 2f, density, true, p);
                        break;
                    }
                    case BAR: {
                        r.set(0, 0, w, h);
                        float rad = Math.min(h / 2f, 28f * density);
                        if (p.shadow > 0) GlassLook.shadow(c, r, rad, density, true, p);
                        if (!GlassLook.videoFrost(c, r, rad, density, p)) {
                            GlassLook.chatDrop(c, r, rad, density, true, GlassLook.VIDEO_MATERIAL, p);
                        } else {
                            if (p.glassGlow > 0) GlassLook.glow(c, r, rad, density, true, p);
                            if (p.edgeHighlight > 0) GlassLook.rim(c, r, rad, density, true, p);
                        }
                        break;
                    }
                    case HEADER: {
                        if (orig != null) orig.draw(c);
                        if (!(v instanceof ViewGroup g) || !textBounds(g, r)) break;
                        float rad = Math.min(r.height() / 2f, 22f * density);
                        if (!GlassLook.videoFrost(c, r, rad, density, p)) {
                            GlassLook.chatDrop(c, r, rad, density, true, GlassLook.VIDEO_MATERIAL, p);
                        } else {
                            if (p.glassGlow > 0) GlassLook.glow(c, r, rad, density, true, p);
                            if (p.edgeHighlight > 0) GlassLook.rim(c, r, rad, density, true, p);
                        }
                        break;
                    }
                    case PILL: {
                        boolean dark = darkUi(v.getContext());
                        r.set(0, 0, w, h);
                        float rad = Math.min(w, h) / 2f;
                        GlassLook.chatDrop(c, r, rad, density, dark, dark ? 0xFF000000 : 0xFFFFFFFF, p);
                        break;
                    }
                }
            } catch (Throwable t) {
                if (orig != null) orig.draw(c);
            }
        }

        /** Union of the visible name and status lines, padded into a capsule. False when none. */
        private boolean textBounds(ViewGroup g, RectF out) {
            boolean any = false;
            float l = 0, t = 0, rr = 0, b = 0;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (!(ch instanceof android.widget.TextView tv) || ch.getVisibility() != View.VISIBLE
                        || ch.getWidth() <= 0 || tv.getText() == null || tv.getText().length() == 0) continue;
                android.text.Layout lay = tv.getLayout();
                float tw = lay == null ? ch.getWidth() : 0;
                if (lay != null) for (int k = 0; k < lay.getLineCount(); k++) tw = Math.max(tw, lay.getLineWidth(k));
                tw = Math.min(tw + ch.getPaddingLeft() + ch.getPaddingRight(), ch.getWidth());
                float cx = ch.getLeft() + ch.getTranslationX() + ch.getWidth() / 2f;
                float cl = cx - tw / 2f, cr = cx + tw / 2f;
                float ct = ch.getTop() + ch.getTranslationY(), cb = ct + ch.getHeight();
                if (!any) { l = cl; t = ct; rr = cr; b = cb; any = true; }
                else { l = Math.min(l, cl); t = Math.min(t, ct); rr = Math.max(rr, cr); b = Math.max(b, cb); }
            }
            if (!any) return false;
            float padX = 22f * density, padY = 4f * density;
            out.set(l - padX, t - padY, rr + padX, b + padY);
            out.intersect(0, 0, g.getWidth(), g.getHeight());
            return !out.isEmpty();
        }

        private int sampledKey;
        private Kind sampled;
        private android.graphics.Bitmap probe;

        /**
         * Grey see-through discs (and no background) become a glass drop; a coloured or filled
         * one (end call, answer, a switched-on mute) keeps its colour under the glass rim.
         * Looked at again only when the background's state or size changes.
         */
        private Kind sample(Drawable orig, int w, int h) {
            if (orig == null) return Kind.DROP;
            Drawable cur = orig.getCurrent();
            int key = System.identityHashCode(cur) * 31 + java.util.Arrays.hashCode(orig.getState());
            key = key * 31 + w * 7 + h;
            if (sampled != null && key == sampledKey) return sampled;
            Kind out = Kind.DROP;
            try {
                final int n = 12;
                if (probe == null) probe = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
                probe.eraseColor(0);
                Canvas pc = new Canvas(probe);
                pc.scale(n / (float) w, n / (float) h);
                orig.draw(pc);
                long a = 0, rr = 0, gg = 0, bb = 0;
                int px = 0;
                for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                    int c = probe.getPixel(x, y);
                    int al = c >>> 24;
                    if (al < 24) continue;
                    px++;
                    a += al;
                    rr += (c >> 16) & 0xFF;
                    gg += (c >> 8) & 0xFF;
                    bb += c & 0xFF;
                }
                if (px > n * n / 5) {
                    float al = a / (float) px / 255f;
                    float r0 = rr / (float) px, g0 = gg / (float) px, b0 = bb / (float) px;
                    float max = Math.max(r0, Math.max(g0, b0)), min = Math.min(r0, Math.min(g0, b0));
                    float sat = max <= 0 ? 0 : (max - min) / max;
                    float lum = (0.2126f * r0 + 0.7152f * g0 + 0.0722f * b0) / 255f;
                    if ((sat > 0.35f && al > 0.5f) || al > 0.75f) out = Kind.TINTED;
                }
            } catch (Throwable ignored) {}
            sampledKey = key;
            sampled = out;
            return out;
        }

        @Override
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
