package ps.reso.instaeclipse.mods.ui.theme;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

import java.lang.reflect.Field;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedHelpers;
import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.ui.UIHookManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Custom Theme: hooks the standard Android resource/color-resolution APIs (Resources.Theme,
 * Resources, Context, TypedArray) plus Activity/PhoneWindow lifecycle, so a custom palette is
 * substituted everywhere Instagram resolves a themed color. Deliberately limited to stable
 * Android SDK surfaces - Instagram's own Compose/React-Native rendering paths need separate,
 * per-version reverse-engineered hooks and are not covered here.
 */
public class IgThemeHook {

    private static volatile boolean installed;
    private static volatile Field typedArrayAttrsField;
    private static volatile Field typedArrayResourcesField;

    /** True once the color hooks are in; they are only installed when the theme is on at startup. */
    public static boolean isInstalled() {
        return installed;
    }

    /**
     * Installs the color hooks on demand, for a theme enabled after startup. Safe from the UI:
     * {@link #install} no-ops when already installed, and every callback is gated on
     * {@link IgThemeEngine#themeEnabled()} so an installed-but-off theme costs nothing.
     */
    public static void ensureInstalled() {
        if (installed || (!FeatureFlags.customThemeEnabled && !FeatureFlags.themeAccentOnly)) return;
        ClassLoader loader = ps.reso.instaeclipse.Xposed.Module.hostClassLoader;
        if (loader == null) return;
        synchronized (IgThemeHook.class) {
            if (installed) return;
            new IgThemeHook().install(loader);
        }
    }

    public void install(ClassLoader classLoader) {
        synchronized (IgThemeHook.class) {
            installLocked(classLoader);
        }
    }

    private void installLocked(ClassLoader classLoader) {
        if (installed) return;
        // These hooks sit on very hot framework methods (getColor, resolveAttribute); on some
        // devices (Android 13 / SM-G780G) that makes ART's JIT crash IG, so they are only installed
        // when the custom theme is on (turning it on later applies after an Instagram restart).
        if (!FeatureFlags.customThemeEnabled && !FeatureFlags.themeAccentOnly) {
            ModuleLog.line("(InstaEclipse | Theme): off -> hooks not installed");
            return;
        }
        try {
            hookResolveAttribute(classLoader);
            hookGetColor(classLoader);
            hookContextGetColor();
            hookTypedArrayGetColor(classLoader);
            IgThemeColorSourceHooks.install(classLoader);
            hookActivityLifecycle();
            hookPhoneWindowColors(classLoader);
            installed = true;
            NotesThemeGuard.hookIfReady();
            FeatureStatusTracker.setHooked("CustomTheme");
            ModuleLog.line("(InstaEclipse | Theme): hooks installed enabled=" + FeatureFlags.customThemeEnabled);
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Theme): hook failed", t);
        }
    }

    private void hookResolveAttribute(final ClassLoader cl) {
        XposedHelpers.findAndHookMethod("android.content.res.Resources$Theme", cl, "resolveAttribute",
                int.class, TypedValue.class, boolean.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                        if (IgColorRemapEngine.isBypassing() || !IgThemeEngine.themeEnabled()) return;
                        int attrId = (Integer) param.args[0];
                        TypedValue out = (TypedValue) param.args[1];
                        if (out == null) return;
                        if (!IgThemeEngine.isInitialized()) {
                            try {
                                Resources res = (Resources) XposedHelpers.getObjectField(param.thisObject, "mResources");
                                if (res != null) IgThemeEngine.ensureInitialized(res, cl);
                            } catch (Throwable ignored) {}
                        }
                        Integer override = IgThemeEngine.colorForAttr(attrId);
                        if (override != null) {
                            IgThemeEngine.applyAttrOverride(attrId, out);
                            param.setResult(true);
                        } else if (IgColorRemapEngine.isReady()) {
                            if ((out.type == TypedValue.TYPE_INT_COLOR_ARGB8 || out.type == TypedValue.TYPE_INT_COLOR_RGB8)) {
                                int remapped = IgColorRemapEngine.remap(out.data);
                                if (remapped != out.data) {
                                    out.data = remapped;
                                    param.setResult(true);
                                }
                            }
                        }
                    }
                });
    }

    private void hookGetColor(final ClassLoader cl) {
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (!IgThemeEngine.themeEnabled() || IgColorRemapEngine.isBypassing()) return;
                int resId = (Integer) param.args[0];
                if (IgThemeEngine.looksLikeDirectColor(resId)) {
                    param.setResult(IgColorRemapEngine.remap(resId));
                    return;
                }
                if (IgThemeEngine.looksLikeResourceId(resId)) {
                    if (!IgThemeEngine.isInitialized()) {
                        Resources res = (Resources) param.thisObject;
                        IgThemeEngine.ensureInitialized(res, cl);
                    }
                    Integer override = IgThemeEngine.colorForResource(resId);
                    if (override != null) param.setResult(override);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (!IgThemeEngine.themeEnabled() || IgColorRemapEngine.isBypassing()
                        || param.getThrowable() != null || !IgColorRemapEngine.isReady()) return;
                int resId = (Integer) param.args[0];
                if (!IgThemeEngine.looksLikeDirectColor(resId) && IgThemeEngine.looksLikeResourceId(resId)
                        && IgThemeEngine.colorForResource(resId) == null) {
                    Object result = param.getResult();
                    if (result instanceof Integer) {
                        int resolved = (Integer) result;
                        int remapped = IgColorRemapEngine.remap(resolved);
                        if (remapped != resolved) param.setResult(remapped);
                    }
                }
            }
        };
        try {
            XposedHelpers.findAndHookMethod(Resources.class, "getColor", int.class, Resources.Theme.class, hook);
        } catch (Throwable ignored) {}
        try {
            XposedHelpers.findAndHookMethod(Resources.class, "getColor", int.class, hook);
        } catch (Throwable ignored) {}
    }

    private void hookContextGetColor() {
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (!IgThemeEngine.themeEnabled() || IgColorRemapEngine.isBypassing()) return;
                int resId = (Integer) param.args[0];
                if (IgThemeEngine.looksLikeDirectColor(resId)) {
                    param.setResult(IgColorRemapEngine.remap(resId));
                    return;
                }
                if (IgThemeEngine.looksLikeResourceId(resId)) {
                    if (!IgThemeEngine.isInitialized()) {
                        Context ctx = (Context) param.thisObject;
                        IgThemeEngine.ensureInitialized(ctx);
                    }
                    Integer override = IgThemeEngine.colorForResource(resId);
                    if (override != null) param.setResult(override);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (!IgThemeEngine.themeEnabled() || IgColorRemapEngine.isBypassing()
                        || param.getThrowable() != null || !IgColorRemapEngine.isReady()) return;
                int resId = (Integer) param.args[0];
                if (!IgThemeEngine.looksLikeDirectColor(resId) && IgThemeEngine.looksLikeResourceId(resId)
                        && IgThemeEngine.colorForResource(resId) == null) {
                    Object result = param.getResult();
                    if (result instanceof Integer) {
                        int resolved = (Integer) result;
                        int remapped = IgColorRemapEngine.remap(resolved);
                        if (remapped != resolved) param.setResult(remapped);
                    }
                }
            }
        };
        try {
            XposedHelpers.findAndHookMethod(Context.class, "getColor", int.class, hook);
        } catch (Throwable ignored) {}
    }

    private void hookTypedArrayGetColor(final ClassLoader cl) {
        XposedHelpers.findAndHookMethod(TypedArray.class, "getColor", int.class, int.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (IgColorRemapEngine.isBypassing() || !IgThemeEngine.themeEnabled()) return;
                try {
                    TypedArray ta = (TypedArray) param.thisObject;
                    int index = (Integer) param.args[0];
                    int[] attrs = typedArrayAttributes(ta);
                    if (attrs == null || index < 0 || index >= attrs.length) return;
                    if (!IgThemeEngine.isInitialized()) {
                        Resources res = typedArrayResources(ta);
                        if (res != null) IgThemeEngine.ensureInitialized(res, cl);
                    }
                    Integer override = IgThemeEngine.colorForAttr(attrs[index]);
                    if (override != null) {
                        param.setResult(override);
                        return;
                    }
                    if (IgColorRemapEngine.isReady()) {
                        Object result = param.getResult();
                        if (result instanceof Integer) {
                            int resolved = (Integer) result;
                            int remapped = IgColorRemapEngine.remap(resolved);
                            if (remapped != resolved) param.setResult(remapped);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    private void hookActivityLifecycle() {
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (!IgThemeEngine.isActive()) return;
                Activity activity = (Activity) param.thisObject;
                IgThemeEngine.ensureInitialized(activity);
                IgColorRemapEngine.ensureBuilt(activity);
                applyWindowColors(activity);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "onCreate", Bundle.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                // Build the remap table before the activity inflates its layout (setContentView runs
                // inside onCreate); otherwise the first header/feed backgrounds are created unthemed
                // and then reused from Android's drawable cache.
                if (!IgThemeEngine.isActive()) return;
                Activity activity = (Activity) param.thisObject;
                IgThemeEngine.ensureInitialized(activity);
                IgColorRemapEngine.ensureBuilt(activity);
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (!IgThemeEngine.isActive()) return;
                Activity activity = (Activity) param.thisObject;
                IgThemeEngine.ensureInitialized(activity);
                IgColorRemapEngine.ensureBuilt(activity);
                applyWindowColors(activity);
            }
        });
    }

    private void hookPhoneWindowColors(ClassLoader cl) {
        XC_MethodHook statusHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (IgThemeEngine.isActive() && !IgThemeEngine.isAccentOnlyMode()) {
                    boolean transparent = ps.reso.instaeclipse.mods.ui.EdgeToEdgeHook.owns(param.thisObject)
                            || ps.reso.instaeclipse.mods.ui.GlassChatHook.ownsWindow(param.thisObject);
                    param.args[0] = transparent ? Color.TRANSPARENT : IgThemeEngine.getActivePalette().statusBar;
                }
            }
        };
        XC_MethodHook navHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (IgThemeEngine.isActive() && !IgThemeEngine.isAccentOnlyMode())
                    param.args[0] = ps.reso.instaeclipse.mods.ui.EdgeToEdgeHook.ownsNavigation(param.thisObject)
                            ? ps.reso.instaeclipse.mods.ui.EdgeToEdgeHook.navigationColor(param.thisObject) : IgThemeEngine.getActivePalette().navigation;
            }
        };
        if (!tryHookPhoneWindow(cl, statusHook, navHook)) tryHookPhoneWindow(null, statusHook, navHook);
    }

    private boolean tryHookPhoneWindow(ClassLoader cl, XC_MethodHook statusHook, XC_MethodHook navHook) {
        try {
            XposedHelpers.findAndHookMethod("com.android.internal.policy.PhoneWindow", cl, "setStatusBarColor", int.class, statusHook);
            XposedHelpers.findAndHookMethod("com.android.internal.policy.PhoneWindow", cl, "setNavigationBarColor", int.class, navHook);
            ModuleLog.line("(InstaEclipse | Theme): PhoneWindow color hooks installed");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** The theme settings Instagram's screens were built with; null until its first screen. */
    private static volatile String appliedTheme;
    /** A theme change waits for Instagram to come back to the front. */
    private static volatile boolean restartPending;

    private static String themeSettings() {
        return FeatureFlags.customThemeEnabled + "|" + FeatureFlags.themePresetId + "|"
                + FeatureFlags.themeLightPresetId + "|" + FeatureFlags.themePaletteJson + "|"
                + FeatureFlags.themeDynamicAccent + "|" + FeatureFlags.themeOledSurfaces + "|"
                + FeatureFlags.themeAccentOnly + "|" + FeatureFlags.themeAccentColor;
    }

    /** Theme settings whose restart prompt the user dismissed: not asked again for them. */
    private static volatile String dismissedTheme;

    /** Called on every resume of Instagram's main screen (UIHookManager). */
    private static final java.util.Set<View> oledWindows =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    public static boolean darkSurface(int color) {
        if (color >>> 24 != 255 || color == 0xff000000) return false;
        int red = (color >>> 16) & 255, green = (color >>> 8) & 255, blue = color & 255;
        int high = Math.max(red, Math.max(green, blue));
        return high <= 91 && high - Math.min(red, Math.min(green, blue)) <= 30;
    }

    /** Neutral very-dark page canvas (e.g. #0C1014 in Compose DM inbox), never cards or text. */
    public static boolean darkCanvasBackground(int color) {
        if (color >>> 24 != 255 || color == 0xff000000) return false;
        int red = (color >>> 16) & 255, green = (color >>> 8) & 255, blue = color & 255;
        int high = Math.max(red, Math.max(green, blue));
        return high <= 30 && high - Math.min(red, Math.min(green, blue)) <= 16;
    }

    /** Uniform AMOLED-friendly search pill surface: ultra-deep obsidian + subtle hairline rim. */
    public static final int OLED_SEARCH_FILL = 0xFF111114;
    public static final int OLED_SEARCH_STROKE = 0x24FFFFFF;

    public static android.graphics.drawable.GradientDrawable oledSearchPill(float dp, float radiusPx) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(OLED_SEARCH_FILL);
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.max(1, Math.round(dp)), OLED_SEARCH_STROKE);
        return g;
    }

    /** Stock dark mode, independent of custom palette hooks. Mutate only plain window surfaces. */
    private static final class OledPass implements android.view.ViewTreeObserver.OnGlobalLayoutListener, Runnable {
        private final View root;
        private final java.util.Map<android.graphics.drawable.Drawable, Integer> saved = new java.util.WeakHashMap<>();
        /** What a search bar had before it got the pill, to give it back when night mode ends. */
        private record SearchLook(android.graphics.drawable.Drawable background,
                                  android.content.res.ColorStateList tint, android.graphics.drawable.Drawable pill) {}
        private final java.util.Map<View, SearchLook> styledSearch = new java.util.WeakHashMap<>();
        private boolean scheduled;
        private long last;
        private int sheetOuterId, sheetInnerId, assetPickerId, profileTabsId, profileBarId;
        private int[] searchIds;
        private boolean idsLoaded;
        OledPass(View root) { this.root = root; }
        @Override public void onGlobalLayout() {
            if (scheduled || !root.isShown()) return;
            long wait = last + 120 - android.os.SystemClock.uptimeMillis();
            if (wait <= 0L) {
                run();
                return;
            }
            scheduled = true;
            root.postDelayed(this, wait);
        }
        @Override public void run() {
            scheduled = false;
            if (!root.isAttachedToWindow()) return;
            last = android.os.SystemClock.uptimeMillis();
            try {
                if (!idsLoaded) {
                    android.content.res.Resources r = root.getResources();
                    String pkg = root.getContext().getPackageName();
                    sheetOuterId = r.getIdentifier("bottom_sheet_container", "id", pkg);
                    sheetInnerId = r.getIdentifier("layout_container_bottom_sheet", "id", pkg);
                    assetPickerId = r.getIdentifier("asset_picker", "id", pkg);
                    profileTabsId = r.getIdentifier("profile_tabs_container", "id", pkg);
                    profileBarId = r.getIdentifier("profile_action_bar", "id", pkg);
                    searchIds = new int[]{
                            r.getIdentifier("action_bar_search_edit_text", "id", pkg),
                            r.getIdentifier("action_bar_search_hints_text_layout", "id", pkg),
                            r.getIdentifier("search_edit_text", "id", pkg),
                            r.getIdentifier("row_search_edit_text", "id", pkg),
                            r.getIdentifier("search_box", "id", pkg),
                            r.getIdentifier("direct_inbox_search_bar", "id", pkg),
                            r.getIdentifier("search_bar_container", "id", pkg)
                    };
                    idsLoaded = true;
                }
                if (!IgThemeEngine.isNightNow()) {
                    for (java.util.Map.Entry<android.graphics.drawable.Drawable,Integer> e : saved.entrySet()) {
                        if (e.getKey() instanceof android.graphics.drawable.ColorDrawable d && d.getColor() == Color.BLACK)
                            d.setColor(e.getValue());
                        else if (e.getKey() instanceof android.graphics.drawable.GradientDrawable g && g.getColor() != null
                                && g.getColor().getDefaultColor() == Color.BLACK) g.setColor(e.getValue());
                    }
                    saved.clear();
                    for (java.util.Map.Entry<View, SearchLook> e : styledSearch.entrySet()) {
                        // Another background by now is Instagram's own for the light theme.
                        if (e.getKey().getBackground() != e.getValue().pill()) continue;
                        e.getKey().setBackground(e.getValue().background());
                        e.getKey().setBackgroundTintList(e.getValue().tint());
                    }
                    styledSearch.clear();
                    return;
                }
                visit(root, 0, root.getResources().getDisplayMetrics().density);
            } catch (RuntimeException ignored) { /* transiently detached host */ }
        }
        private boolean isSearchPillId(int id) {
            if (id == View.NO_ID || searchIds == null) return false;
            for (int sid : searchIds) if (sid != 0 && sid == id) return true;
            return false;
        }
        private void visit(View v, int depth, float dp) {
            if (depth > 48 || v.getVisibility() != View.VISIBLE || Boolean.TRUE.equals(v.getTag(R.id.tag_module_dialog_root))
                    || v instanceof android.view.SurfaceView || v instanceof android.view.TextureView
                    || v instanceof android.widget.ImageView || v.getClass().getName().startsWith("ps.reso.")) return;
            if (ps.reso.instaeclipse.mods.ui.GlassTopBarHook.isInboxHeader(v)) return;
            int id = v.getId();
            if (id != View.NO_ID && (id == sheetOuterId || id == sheetInnerId
                    || (id == assetPickerId && assetPickerId != 0 && FeatureFlags.glassSheets)
                    || id == profileTabsId || id == profileBarId)) {
                return;
            }
            if (FeatureFlags.themeOledSurfaces && isSearchPillId(id)
                    && v.getWidth() >= root.getWidth() * .55f && v.getHeight() >= 28 * dp && v.getHeight() <= 60 * dp) {
                if (!styledSearch.containsKey(v)) {
                    android.graphics.drawable.Drawable pill = oledSearchPill(dp, v.getHeight() / 2f);
                    styledSearch.put(v, new SearchLook(v.getBackground(), v.getBackgroundTintList(), pill));
                    v.setBackgroundTintList(null);
                    v.setBackground(pill);
                }
                return;
            }
            android.graphics.drawable.Drawable bg = v.getBackground();
            if (bg != null && bg.getClass().getName().startsWith("ps.reso.")) return;
            boolean fullWidth = v.getWidth() >= root.getWidth() * .8f;
            if ((v instanceof android.view.ViewGroup || fullWidth)
                    && v.getWidth() >= 40 * dp && v.getHeight() >= 16 * dp) {
                if (v.getBackgroundTintList() == null) {
                    paintDarkDrawable(bg, false);
                } else if (fullWidth && darkCanvasBackground(v.getBackgroundTintList().getDefaultColor())) {
                    v.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.BLACK));
                }
            }
            if (v instanceof android.view.ViewGroup group)
                for (int i = 0; i < group.getChildCount(); i++) visit(group.getChildAt(i), depth + 1, dp);
        }

        private void paintDarkDrawable(android.graphics.drawable.Drawable bg, boolean strictCanvasOnly) {
            if (bg == null) return;
            if (bg instanceof android.graphics.drawable.ColorDrawable d) {
                int c = d.getColor();
                if (strictCanvasOnly ? darkCanvasBackground(c) : darkSurface(c)) {
                    saved.put(d, c);
                    d.mutate();
                    d.setColor(Color.BLACK);
                }
            } else if (bg instanceof android.graphics.drawable.GradientDrawable g
                    && g.getShape() == android.graphics.drawable.GradientDrawable.RECTANGLE
                    && g.getColor() != null) {
                int c = g.getColor().getDefaultColor();
                boolean match = g.isStateful() ? darkCanvasBackground(c)
                        : (strictCanvasOnly ? darkCanvasBackground(c) : darkSurface(c));
                if (match) {
                    saved.put(g, c);
                    g.mutate();
                    g.setColor(Color.BLACK);
                }
            } else if (bg instanceof android.graphics.drawable.DrawableWrapper dw) {
                paintDarkDrawable(dw.getDrawable(), true);
            } else if (bg instanceof android.graphics.drawable.LayerDrawable ld) {
                for (int i = 0; i < ld.getNumberOfLayers(); i++) {
                    if (ld.getId(i) == android.R.id.mask) continue;
                    paintDarkDrawable(ld.getDrawable(i), true);
                }
            } else if (bg instanceof android.graphics.drawable.StateListDrawable) {
                paintDarkDrawable(bg.getCurrent(), true);
            }
        }
    }

    public static void onResume(Activity activity) {
        if (activity != null && activity.getWindow() != null) {
            if (FeatureFlags.themeOledSurfaces && !IgThemeEngine.isActive()) {
                ps.reso.instaeclipse.mods.ui.GlassChatHook.ensureOledComposeHook(activity.getClassLoader());
            }
            View decor = activity.getWindow().getDecorView();
            if (oledWindows.add(decor)) {
                OledPass pass = new OledPass(decor);
                decor.getViewTreeObserver().addOnGlobalLayoutListener(pass);
                decor.post(pass);
            }
        }
        if (appliedTheme == null) appliedTheme = themeSettings();
        if (restartPending || !themeSettings().equals(appliedTheme)) {
            restartPending = false;
            // After the window is attached, or the card has no screen to sit on.
            activity.getWindow().getDecorView().postDelayed(() -> restartFor(activity), 400);
        }
    }

    /**
     * Called after a theme change (from the menu, or synced from the app) so it shows right away.
     * Screens that are already built keep their colors, so Instagram has to build them again.
     * Recreating the screen is not enough: Instagram 459 brings Home and Search back empty after
     * an Activity.recreate(). So a card asks to restart it (see {@link #restartFor}), only when a theme
     * setting really changed (every synced setting lands here). With the InstaEclipse menu open,
     * that waits for the menu to close; with Instagram in the background, for it to come back.
     */
    public static void refreshCurrentActivity() {
        String now = themeSettings();
        if (appliedTheme == null) return;
        Activity activity = UIHookManager.getCurrentActivity();
        if (now.equals(appliedTheme)) {
            // Changed back to the theme on screen: no restart needed any more.
            if (activity != null) ps.reso.instaeclipse.utils.toast.IeToast.hideAction(activity);
            return;
        }
        // Without the hooks (theme was off at startup) the restart installs them.
        if (activity == null || activity.isFinishing() || !inFront()) {
            restartPending = true;
            return;
        }
        if (ps.reso.instaeclipse.utils.dialog.DialogUtils.isMenuOpen()) {
            ps.reso.instaeclipse.utils.dialog.DialogUtils.afterMenuClosed(() -> restartFor(activity));
            return;
        }
        restartFor(activity);
    }

    /** Instagram is on screen (not paused behind the InstaEclipse app). */
    private static boolean inFront() {
        try {
            android.app.ActivityManager.RunningAppProcessInfo info = new android.app.ActivityManager.RunningAppProcessInfo();
            android.app.ActivityManager.getMyMemoryState(info);
            return info.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * Asks to restart Instagram with a card at the bottom of the screen (text + Restart button),
     * rather than restarting on its own. Tapping the card dismisses it for this theme; changing the
     * theme back to the one on screen removes it.
     */
    private static void restartFor(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        String now = themeSettings();
        if (now.equals(appliedTheme)) {
            ps.reso.instaeclipse.utils.toast.IeToast.hideAction(activity);
            return;
        }
        if (now.equals(dismissedTheme)) return;
        ModuleLog.line("(InstaEclipse | Theme): theme changed, asking to restart Instagram to apply it");
        ps.reso.instaeclipse.utils.toast.IeToast.withAction(activity,
                ps.reso.instaeclipse.utils.i18n.I18n.t(activity, ps.reso.instaeclipse.R.string.theme_restart_prompt),
                ps.reso.instaeclipse.utils.i18n.I18n.t(activity, ps.reso.instaeclipse.R.string.theme_restart_button),
                () -> {
                    appliedTheme = themeSettings();
                    ModuleLog.line("(InstaEclipse | Theme): restarting Instagram for the new theme");
                    ps.reso.instaeclipse.utils.core.RestartActivity.restartHost(activity);
                },
                () -> dismissedTheme = now).show();
    }

    static void applyWindowColors(Activity activity) {
        // Accent-only recolor must not repaint the status/navigation bars or the window background.
        if (activity == null || !IgThemeEngine.isActive() || IgThemeEngine.isAccentOnlyMode()) return;
        try {
            IgThemePalette palette = IgThemeEngine.getActivePalette();
            Window window = activity.getWindow();
            if (window == null) return;
            window.setStatusBarColor(palette.statusBar);
            window.setNavigationBarColor(palette.navigation);
            View decor = window.getDecorView();
            if (decor != null) decor.setBackgroundColor(palette.background);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setStatusBarContrastEnforced(false);
                window.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    boolean lightBg = Color.red(palette.background) + Color.green(palette.background) + Color.blue(palette.background) > 382;
                    controller.setSystemBarsAppearance(lightBg ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
                return;
            }
            applyLegacySystemUiVisibility(window, palette.background);
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private static void applyLegacySystemUiVisibility(Window window, int backgroundColor) {
        int flags = window.getDecorView().getSystemUiVisibility();
        boolean lightBg = Color.red(backgroundColor) + Color.green(backgroundColor) + Color.blue(backgroundColor) > 382;
        if (lightBg) {
            flags = flags | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags = flags & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        window.getDecorView().setSystemUiVisibility(flags);
    }

    private static int[] typedArrayAttributes(TypedArray ta) {
        try {
            Field field = typedArrayAttrsField;
            if (field == null) {
                field = TypedArray.class.getDeclaredField("mAttributes");
                field.setAccessible(true);
                typedArrayAttrsField = field;
            }
            return (int[]) field.get(ta);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Resources typedArrayResources(TypedArray ta) {
        try {
            Field field = typedArrayResourcesField;
            if (field == null) {
                field = TypedArray.class.getDeclaredField("mResources");
                field.setAccessible(true);
                typedArrayResourcesField = field;
            }
            return (Resources) field.get(ta);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
