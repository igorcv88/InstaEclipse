package ps.reso.instaeclipse.mods.extras;

import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.ui.seekbar.SeekBarArt;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Pull to refresh with the Characters design: Instagram's refresh view
 * (RefreshableNestedScrollingParent) hands the drawing of its spinner to a renderer, with how far
 * the list is pulled. While a design is chosen the renderer draws the character instead: it walks
 * and stretches as you pull, and runs along its track while the feed loads. Off, nothing changes.
 */
public final class RefreshCharacterHook {

    private static final String TAG = "(InstaEclipse | RefreshCharacter): ";
    private static final String PARENT_CLASS = "com.instagram.ui.widget.refresh.RefreshableNestedScrollingParent";
    private static final long LAP_MS = 1400;

    private static final class State {
        SeekBarArt art;
        boolean refreshing;
        long since;
    }

    private static final Map<Object, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Set<Class<?>> HOOKED = Collections.synchronizedSet(new HashSet<>());
    private static Class<?> parentClass;
    private static String drawName, stateName;
    private static final android.graphics.Paint MOTIF = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    private static volatile boolean loggedDraw, loggedFailure;

    public void install(ClassLoader cl) {
        try {
            parentClass = cl.loadClass(PARENT_CLASS);
            Method setRenderer = null;
            for (Method m : parentClass.getDeclaredMethods()) {
                if (m.getName().equals("setRenderer") && m.getParameterTypes().length == 1) setRenderer = m;
            }
            if (setRenderer == null) throw new NoSuchMethodException("setRenderer");
            // The renderer interface: one draw call (canvas, list, parent, pull, distance, flag) and one "refreshing" call.
            Class<?> api = setRenderer.getParameterTypes()[0];
            for (Method m : api.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 6 && p[0] == Canvas.class && p[2] == parentClass && p[3] == float.class && p[4] == int.class) drawName = m.getName();
                else if (p.length == 1 && p[0] == boolean.class && m.getReturnType() == void.class) stateName = m.getName();
            }
            if (drawName == null || stateName == null) throw new NoSuchMethodException("renderer draw/state in " + api.getName());
            XposedBridge.hookMethod(setRenderer, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object r = param.args[0];
                    if (r != null) hookRenderer(r.getClass());
                }
            });
            ModuleLog.line(TAG + "✅ " + PARENT_CLASS + " renderer " + api.getName() + "." + drawName);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
        }
    }

    private static void hookRenderer(Class<?> c) {
        if (!HOOKED.add(c)) return;
        try {
            Method draw = null, state = null;
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isAbstract(m.getModifiers())) continue;
                Class<?>[] p = m.getParameterTypes();
                if (m.getName().equals(drawName) && p.length == 6 && p[0] == Canvas.class) draw = m;
                else if (m.getName().equals(stateName) && p.length == 1 && p[0] == boolean.class) state = m;
            }
            if (draw == null) return;
            XposedBridge.hookMethod(draw, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    int style = FeatureFlags.seekBarDesign(FeatureFlags.seekBarRefresh);
                    if (style <= 0 || !SeekBarArt.available(style)) return;
                    JitGuard.tick(param.method);
                    try {
                        View list = (View) param.args[1];
                        if (draw(state(param.thisObject), (Canvas) param.args[0], (View) param.args[2],
                                list.getTop() + list.getPaddingTop(), (float) param.args[3], (int) param.args[4], style))
                            param.setResult(null);
                    } catch (Throwable t) {
                        if (!loggedFailure) {
                            loggedFailure = true;
                            ModuleLog.error(TAG + "draw failed, using Instagram's spinner: " + t);
                        }
                    }
                }
            });
            if (state != null) {
                XposedBridge.hookMethod(state, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        State s = state(param.thisObject);
                        boolean on = (boolean) param.args[0];
                        if (on && !s.refreshing) s.since = SystemClock.uptimeMillis();
                        s.refreshing = on;
                    }
                });
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ renderer " + c.getName() + ": " + t);
        }
    }

    private static State state(Object renderer) {
        synchronized (STATES) {
            State s = STATES.get(renderer);
            if (s == null) STATES.put(renderer, s = new State());
            return s;
        }
    }

    private static boolean draw(State s, Canvas c, View parent, float top, float pull, int distance, int style) {
        if (pull <= 0f || distance <= 0) return false;
        if (s.art == null || s.art.style() != style) s.art = new SeekBarArt(style);
        SeekBarArt art = s.art;
        float dp = parent.getResources().getDisplayMetrics().density;
        float open = pull * distance;              // how far the list is pulled down right now
        float w = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        if (w <= 0f) return false;
        float u = Math.min(dp * 1.15f, distance / 44f);
        float below = art.below() * u, above = 30f * u;
        // The design stretches with the pull: a short track that grows, and taller characters past the refresh point.
        float grow = Math.min(pull, 1f);
        float half = w * (0.18f + 0.24f * grow);
        float mid = parent.getPaddingLeft() + w / 2f;
        float sy = Math.max(0.55f, Math.min(1.45f, open / distance));
        float cy = Math.min((open + above - below) / 2f, open - below * sy);
        long now = SystemClock.uptimeMillis();
        float prog = s.refreshing ? ((now - s.since) % LAP_MS) / (float) LAP_MS : grow;
        int n = c.save();
        boolean drawn;
        try {
            c.translate(0f, top);
            c.clipRect(0f, 0f, parent.getWidth(), open + 1f);
            c.scale(1f, sy, mid, cy);
            art.tint(null);
            drawn = art.draw(c, mid - half, mid + half, cy, prog, s.refreshing, u, now);
            if (drawn && ps.reso.instaeclipse.ui.seekbar.Motifs.has(style)) {
                // The character's own things circle round it: further ones smaller and dimmer.
                float ph = s.refreshing ? (now - s.since) / 700f : grow * 2.2f;
                float show = Math.min(1f, grow * 1.4f);
                for (int i = 0; i < 4; i++) {
                    double ang = ph + i * Math.PI / 2;
                    float depth = 0.5f + 0.5f * (float) Math.sin(ang);
                    float x = mid + (float) Math.cos(ang) * half * 0.9f, y = cy - 16f * u + (float) Math.sin(ang) * 6f * u;
                    ps.reso.instaeclipse.ui.seekbar.Motifs.draw(c, MOTIF, style, i, x, y, (3.2f + 1.8f * depth) * u * show,
                            (float) Math.toDegrees(ang) * 0.25f, 0.5f + 0.5f * depth, false);
                }
            }
        } finally {
            c.restoreToCount(n);
        }
        if (!drawn) return false;
        if (!loggedDraw) {
            loggedDraw = true;
            ModuleLog.line(TAG + "first draw: style " + style + ", distance " + distance + ", pull " + pull + ", width " + parent.getWidth());
        }
        parent.postInvalidateOnAnimation();
        return true;
    }

    // ---- Profiles: their pull to refresh is a separate spinner view, not the renderer above ----

    private static int profileSpinnerId, profileContentId;
    private static volatile boolean loggedProfile;

    /**
     * Profiles (yours and other people's, also opened from a chat) pull with their own spinner view
     * (swipe_refresh_animated_progressbar_container) while the header is pushed down. A drawable in
     * the parent's overlay draws the character over the gap the push opens and hides the spinner.
     */
    public static void attachProfile(View anyInScreen) {
        try {
            if (anyInScreen == null || FeatureFlags.seekBarDesign(FeatureFlags.seekBarRefresh) <= 0) return;
            View root = anyInScreen.getRootView();
            if (profileSpinnerId == 0) {
                profileSpinnerId = idOf(root, "swipe_refresh_animated_progressbar_container");
                profileContentId = idOf(root, "tab_appbar");
            }
            if (profileSpinnerId == 0) return;
            attachUnder(root, 0);
        } catch (Throwable t) {
            if (!loggedProfile) {
                loggedProfile = true;
                ModuleLog.error(TAG + "profile attach failed: " + t);
            }
        }
    }

    private static int idOf(View root, String name) {
        android.content.res.Resources r = root.getResources();
        int id = r.getIdentifier(name, "id", root.getContext().getPackageName());
        return id != 0 ? id : r.getIdentifier(name, "id", "com.instagram.android");
    }

    private static void attachUnder(View v, int depth) {
        if (depth > 40) return;
        if (v.getId() == profileSpinnerId && v.getParent() instanceof android.view.ViewGroup p) {
            if (p.getTag(profileSpinnerId) == null) {
                View content = profileContentId != 0 ? p.findViewById(profileContentId) : null;
                if (content != null && content.getParent() == p) {
                    ProfileDrawable d = new ProfileDrawable(v, content, p);
                    d.setBounds(0, 0, 1 << 14, 1 << 14);
                    p.getOverlay().add(d);
                    p.setTag(profileSpinnerId, d);
                    // The header moves by its translation alone, which doesn't redraw the parent or
                    // its overlay: redraw it whenever the push changes.
                    d.watch(p);
                    if (!loggedProfile) {
                        loggedProfile = true;
                        ModuleLog.line(TAG + "profile spinner found, content at " + content.getTop() + " spinner at " + v.getTop());
                    }
                }
            }
            return;
        }
        if (v instanceof android.view.ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) attachUnder(g.getChildAt(i), depth + 1);
        }
    }

    private static final class ProfileDrawable extends android.graphics.drawable.Drawable {
        final java.lang.ref.WeakReference<View> spinner, content, parent;
        final State s = new State();
        float lastPush;
        long changedAt;
        boolean hid;

        ProfileDrawable(View spinner, View content, View parent) {
            this.spinner = new java.lang.ref.WeakReference<>(spinner);
            this.content = new java.lang.ref.WeakReference<>(content);
            this.parent = new java.lang.ref.WeakReference<>(parent);
        }

        private float seenY = Float.NaN;

        void watch(View p) {
            android.view.ViewTreeObserver.OnPreDrawListener l = new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    View ct = content.get(), pv = parent.get();
                    if (ct == null || pv == null || !pv.isAttachedToWindow()) {
                        if (pv != null) pv.getViewTreeObserver().removeOnPreDrawListener(this);
                        return true;
                    }
                    float y = ct.getY();
                    if (y != seenY) {
                        seenY = y;
                        pv.invalidate();
                    }
                    return true;
                }
            };
            p.getViewTreeObserver().addOnPreDrawListener(l);
        }

        @Override
        public void draw(Canvas c) {
            View sp = spinner.get(), ct = content.get(), p = parent.get();
            if (sp == null || ct == null || p == null) return;
            // Instagram's spinner stays hidden for the whole pull, also while the gap is still too
            // small for the character, so the two never swap back and forth.
            boolean drawn = false, hide = false;
            try {
                int style = FeatureFlags.seekBarDesign(FeatureFlags.seekBarRefresh);
                // At rest the header starts where the spinner does; a pull pushes it down.
                float push = ct.getY() - sp.getTop();
                if (style > 0 && SeekBarArt.available(style) && push >= 1f && sp.getHeight() > 0) {
                    hide = true;
                    long now = SystemClock.uptimeMillis();
                    if (Math.abs(push - lastPush) > 0.5f) {
                        lastPush = push;
                        changedAt = now;
                        s.refreshing = false;
                    } else if (!s.refreshing && now - changedAt > 180) {
                        // The header holds still away from the top: the profile is loading.
                        s.refreshing = true;
                        s.since = now;
                    }
                    drawn = RefreshCharacterHook.draw(s, c, p, sp.getTop(), push / sp.getHeight(), sp.getHeight(), style);
                } else {
                    lastPush = 0f;
                    s.refreshing = false;
                }
            } catch (Throwable t) {
                if (!loggedFailure) {
                    loggedFailure = true;
                    ModuleLog.error(TAG + "profile draw failed, using Instagram's spinner: " + t);
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 29 && hide != hid) {
                hid = hide;
                sp.setTransitionAlpha(hide ? 0f : 1f);
            }
            if (hide && !drawn) p.postInvalidateOnAnimation();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
