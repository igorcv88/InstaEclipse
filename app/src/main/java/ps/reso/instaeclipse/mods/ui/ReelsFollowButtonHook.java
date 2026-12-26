package ps.reso.instaeclipse.mods.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewParent;

import java.lang.reflect.Constructor;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.ui.ResIds;

/**
 * Hides the inline Follow button next to the author's name on Reels.
 *
 * <p>On Instagram 459 / 460 the Reels author row mounts a real
 * {@code com.instagram.user.follow.FollowButton} (a FollowButtonBase) whose binder sets the id
 * {@code inline_follow_button} (InlineFollowButtonComponent). The same component is used in feed
 * rows and elsewhere, so every FollowButtonBase gets an attach watcher and is hidden only when it
 * sits inside a Reels container. Litho / Compose recycle mount views between hosts, so placement
 * is decided again on every attach and a button that moves out of Reels gets its visibility back.
 * A layout listener keeps the button hidden when Instagram shows it again while bound.
 *
 * <p>Install: {@code new ReelsFollowButtonHook().install(classLoader)}; status "HideReelsFollowButton".
 */
public class ReelsFollowButtonHook {

    private static final String TAG = "(InstaEclipse | ReelsFollow) ";
    static final String STATUS = "HideReelsFollowButton";
    private static final String BASE = "com.instagram.user.follow.FollowButtonBase";
    private static final String[] REELS_ANCESTORS = {
            "clips_viewer_container", "clips_items_view", "clips_item_overlay_component",
            "clips_author_info_component", "clips_ufi_component", "clips_video_container"};

    /** Buttons we hid, with the visibility they had before. */
    private static final Map<View, Integer> HIDDEN = new WeakHashMap<>();

    public void install(ClassLoader cl) {
        try {
            Class<?> base = Class.forName(BASE, false, cl);
            XC_MethodHook onCreate = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!(param.thisObject instanceof View v)) return;
                    v.addOnAttachStateChangeListener(WATCHER);
                    v.addOnLayoutChangeListener(KEEP_HIDDEN);
                }
            };
            int n = 0;
            for (Constructor<?> c : base.getDeclaredConstructors()) {
                Class<?>[] p = c.getParameterTypes();
                if (p.length == 0 || p[0] != Context.class) continue;
                XposedBridge.hookMethod(c, onCreate);
                n++;
            }
            if (n == 0) {
                FeatureStatusTracker.setMissing(STATUS, "FollowButtonBase has no (Context, ...) constructor");
                ModuleLog.line(TAG + "❌ no FollowButtonBase(Context, ...) constructor");
                return;
            }
            FeatureStatusTracker.setHooked("HideReelsFollowButton");
            // The Extras "Clean up Reels: no Follow button" switch shares this path: its Litho
            // render hook (ReelsCleanupHook) finds nothing on 460, where the marker moved into a
            // private two-argument helper.
            FeatureStatusTracker.setHooked("reelsHideFollow");
            ModuleLog.line(TAG + "✅ hooked " + n + " FollowButtonBase constructors");
        } catch (ClassNotFoundException e) {
            FeatureStatusTracker.setMissing(STATUS, "no FollowButtonBase class in this Instagram");
        } catch (Throwable t) {
            FeatureStatusTracker.setBroken(STATUS, String.valueOf(t));
            ModuleLog.error(TAG + "❌ " + t);
        }
    }

    /** Either switch: this feature or the Extras "reelsHideFollow". */
    static boolean on() {
        return FeatureFlags.hideReelsFollowButton || FeatureFlags.reelsHideFollow;
    }

    private static final View.OnAttachStateChangeListener WATCHER = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View v) {
            try {
                if (on() && insideReels(v)) hide(v);
                else release(v);
            } catch (Throwable ignored) { }
        }

        @Override public void onViewDetachedFromWindow(View v) { }
    };

    private static final View.OnLayoutChangeListener KEEP_HIDDEN =
            (v, l, t, r, b, ol, ot, or, ob) -> {
                try {
                    boolean ours;
                    synchronized (HIDDEN) { ours = HIDDEN.containsKey(v); }
                    if (!ours) return;
                    if (!on()) release(v);
                    else if (v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
                } catch (Throwable ignored) { }
            };

    private static void hide(View v) {
        synchronized (HIDDEN) {
            if (!HIDDEN.containsKey(v)) HIDDEN.put(v, v.getVisibility());
        }
        if (v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
    }

    private static void release(View v) {
        Integer before;
        synchronized (HIDDEN) { before = HIDDEN.remove(v); }
        if (before != null && v.getVisibility() == View.GONE) v.setVisibility(before);
    }

    static boolean insideReels(View v) {
        Context ctx = v.getContext();
        int[] ids = new int[REELS_ANCESTORS.length];
        for (int i = 0; i < ids.length; i++) ids[i] = ResIds.id(ctx, REELS_ANCESTORS[i]);
        int depth = 0;
        for (ViewParent p = v.getParent(); p instanceof View && depth < 40; p = p.getParent(), depth++) {
            int id = ((View) p).getId();
            if (id == View.NO_ID || id == 0) continue;
            for (int want : ids) if (want != 0 && id == want) return true;
        }
        return false;
    }
}
