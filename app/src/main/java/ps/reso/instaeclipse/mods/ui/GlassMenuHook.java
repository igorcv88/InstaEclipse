package ps.reso.instaeclipse.mods.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.BlendModeColorFilter;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.widget.ImageView;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.PopupWindow;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedHelpers;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.mods.ui.theme.IgThemeEngine;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass pop-up menus: small menus that open next to a button (switch {@code glassMenus}).
 *
 * <p>Instagram's pop-up menus (the IGDS context menu {@code IgdsContextMenu}, plain
 * {@link PopupWindow}s, {@code ListPopupWindow}/{@code PopupMenu} drop-downs) live in their own
 * window, so the RenderEffect backdrop used by the other glass surfaces can't see the app behind
 * them. Instead the menu's plain fill is swapped for a rounded glass background ({@link
 * GlassConfig.Surface#SHEETS} look), and when the system allows cross-window blur the window's own
 * background blur (Android 12+) is drawn under the tint. Without it the tint stays a little
 * thicker (frosted). Our own module pop-ups are marked with
 * {@link IgColorRemapEngine#markModuleDialogView} and are left alone; tooltips, full-width
 * overlays and anything holding a video are skipped too.
 */
public final class GlassMenuHook {
    private static final String TAG = "(InstaEclipse | GlassMenu) ";
    private static volatile boolean installed;
    /** Popups we styled, with their glass, so the after-show step can add the window blur. */
    private static final Map<PopupWindow, MenuGlass> styled = new WeakHashMap<>();
    private static boolean styledLogged, blurLogged, noBlurLogged;
    private static int skipLogs;
    private static Method createBlur;
    private static boolean createBlurFailed;

    private GlassMenuHook() {}

    static boolean on() { return FeatureFlags.glassMenus && Build.VERSION.SDK_INT >= 31; }

    private static final java.util.Set<View> watchedDecor = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static int contextMenuItemId = -1;
    private static long commentMenuUntil;

    private static boolean commentsOn() { return on() || GlassSheetHook.on(); }

    public static void commentMenuOpening() {
        if (!commentsOn() || android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (commentMenuUntil > now + 750) return;
        commentMenuUntil = now + 1000;
        for (View decor : new java.util.ArrayList<>(watchedDecor)) {
            if (decor == null || !decor.isShown()) continue;
            // Some IGDS overlays never move focus off the activity.
            Runnable inspect = () -> {
                if (!commentsOn() || !decor.isShown() || !decor.isAttachedToWindow()) return;
                inspectPopups(decor);
                try { if (on()) styleInWindowContextMenu(decor); } catch (RuntimeException ignored) {}
            };
            decor.postDelayed(inspect, 80);
            decor.postDelayed(inspect, 340);
            decor.postDelayed(inspect, 740);
        }
    }

    /** Called on every resume of the main activity (UIHookManager.setupHooks) and on live toggle. */
    public static void watchActivity(Activity a) {
        if (a == null || !commentsOn()) return;
        install();
        View decor = a.getWindow() != null ? a.getWindow().getDecorView() : null;
        if (decor != null && watchedDecor.add(decor)) {
            observePress(a);
            decor.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
                if (!focused && commentsOn()) {
                    decor.postOnAnimation(() -> inspectPopups(decor));
                    decor.postDelayed(() -> inspectPopups(decor), 180);
                }
            });
            decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                if (!on() || !decor.isShown()) return;
                try { styleInWindowContextMenu(decor); } catch (Throwable ignored) {}
            });
        }
    }

    // Observe only. Never consume, replay or delay the event delivered to IG.
    private static final java.util.Set<Method> pressHooks = new java.util.HashSet<>();
    private static void observePress(Activity activity) {
        try {
            Method dispatch = activity.getClass().getMethod("dispatchTouchEvent", android.view.MotionEvent.class);
            if (pressHooks.contains(dispatch)) return;
            ps.reso.instaeclipse.compat.XposedBridge.hookMethod(dispatch, new XC_MethodHook() {
                private final Runnable probe = GlassMenuHook::commentMenuOpening;
                private java.lang.ref.WeakReference<View> press = new java.lang.ref.WeakReference<>(null);
                private float x, y;
                private int slop;
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.args[0] instanceof android.view.MotionEvent e)) return;
                    int action = e.getActionMasked();
                    View pending = press.get();
                    if (pending != null) {
                        if (action == android.view.MotionEvent.ACTION_MOVE &&
                                Math.abs(e.getRawX() - x) <= slop && Math.abs(e.getRawY() - y) <= slop) return;
                        pending.removeCallbacks(probe);
                        press.clear();
                    }
                    if (action != android.view.MotionEvent.ACTION_DOWN || !commentsOn()
                            || !(param.thisObject instanceof Activity a) || a.getWindow() == null) return;
                    View decor = a.getWindow().peekDecorView();
                    if (decor == null || !watchedDecor.contains(decor)
                            || !GlassSheetHook.sheetCovers(decor, e.getRawX(), e.getRawY())) return;
                    x = e.getRawX();
                    y = e.getRawY();
                    slop = android.view.ViewConfiguration.get(a).getScaledTouchSlop();
                    press = new java.lang.ref.WeakReference<>(decor);
                    decor.postDelayed(probe, Math.max(100, android.view.ViewConfiguration.getLongPressTimeout() - 100));
                }
            });
            pressHooks.add(dispatch);
        } catch (Throwable t) { ModuleLog.errorOnce(TAG + "comment gesture " + t.getClass().getSimpleName()); }
    }

    @android.annotation.SuppressLint("NewApi")
    private static void inspectPopups(View decor) {
        if (!commentsOn() || !decor.isAttachedToWindow()) return;
        try {
            java.util.List<View> roots = android.view.inspector.WindowInspector.getGlobalWindowViews();
            boolean signal = android.os.SystemClock.uptimeMillis() <= commentMenuUntil;
            if (signal || GlassSheetHook.hasComments(decor)) inspectPair(decor, roots, signal);
            if (on()) for (View root : roots) profileWindow(decor, root);
        } catch (Throwable t) { ModuleLog.errorOnce(TAG + "inspect " + t.getClass().getSimpleName()); }
    }

    static boolean menuSize(int w, int h, int screen, float dp) {
        return screen > 0 && w >= screen * .22f && w <= screen * .72f
                && h >= 68 * dp && h <= 480 * dp;
    }

    // IG 460 may put the two cards in a dialog, the activity or separate
    // windows. Match their visual bounds on the screen, irrespective of IDs.
    private static void inspectPair(View decor, java.util.List<View> roots, boolean signal) {
        int width = decor.getWidth();
        if (!decor.isShown() || width <= 0) return;
        float dp = decor.getResources().getDisplayMetrics().density;
        java.util.ArrayList<View> menus = new java.util.ArrayList<>(), rows = new java.util.ArrayList<>();
        if (signal) collectCards(decor, width, dp, menus, rows, 0);
        for (int i = 0; i < roots.size(); i++) {
            View r = roots.get(i);
            if (r == decor || !r.isShown() || !r.isAttachedToWindow()
                    || r.getDisplay() == null || decor.getDisplay() == null
                    || r.getDisplay().getDisplayId() != decor.getDisplay().getDisplayId()
                    || IgColorRemapEngine.isModuleUiView(r)) continue;
            if (!(r.getLayoutParams() instanceof WindowManager.LayoutParams lp)
                    || lp.type >= WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW) continue;
            if (lp.type >= WindowManager.LayoutParams.FIRST_SUB_WINDOW
                    && !decor.getWindowToken().equals(r.getApplicationWindowToken())
                    && !decor.getWindowToken().equals(lp.token)) continue;
            collectCards(r, width, dp, menus, rows, 0);
        }

        int[] m = new int[2], p = new int[2];
        for (View menu : menus) {
            menu.getLocationOnScreen(m);
            for (View row : rows) {
                row.getLocationOnScreen(p);
                if (m[0] < p[0] - 12 * dp || m[0] + menu.getWidth() > p[0] + row.getWidth() + 12 * dp
                        || !adjacent(p[1], p[1] + row.getHeight(), m[1], m[1] + menu.getHeight(), dp)) continue;
                if (menu.getBackground() instanceof MenuGlass && row.getBackground() instanceof MenuGlass) return;
                android.util.Log.i("IEGlass", "menu=" + shape(menu) + " selection=" + shape(row));
                if (!(menu.getBackground() instanceof MenuGlass)) stylePopupCard(decor, menu, row, true);
                if (!(row.getBackground() instanceof MenuGlass)) stylePopupCard(decor, row, menu, true);
                return;
            }
        }
        if (signal) android.util.Log.i("IEGlass", "windows=" + roots.size() + " menus=" + menus.size()
                + " rows=" + rows.size() + (menus.isEmpty() ? "" : " first=" + shape(menus.get(0))));
    }

    private static String shape(View v) {
        return v.getClass().getSimpleName() + "[" + v.getWidth() + "x" + v.getHeight() + "]"
                + (v.getBackground() == null ? "-" : v.getBackground().getClass().getSimpleName());
    }

    private static boolean actionStack(ViewGroup group, float dp, int depth) {
        if (depth > 6) return false;
        int first = Integer.MIN_VALUE;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getWidth() < group.getWidth() * .55f
                    || child.getHeight() < 22 * dp) continue;
            if (first != Integer.MIN_VALUE && Math.abs(child.getTop() - first) >= 22 * dp) return true;
            first = child.getTop();
            if (child instanceof ViewGroup nested && nested.getHeight() >= group.getHeight() * .75f
                    && actionStack(nested, dp, depth + 1)) return true;
        }
        return group.getClass().getSimpleName().contains("ContextMenu");
    }

    static void collectCards(View v, int width, float dp, java.util.List<View> menus,
                             java.util.List<View> rows, int depth) {
        if (depth > 32 || v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0
                || v.getWidth() < .2f * width || v.getHeight() < 24 * dp) return;
        if (v instanceof ViewGroup group) {
            // The lifted clone lives outside the scrolling comment list.
            if (v.getWidth() >= width * .86f && (v.getId() == android.R.id.list
                    || v.getClass().getSimpleName().endsWith("RecyclerView"))) return;
            for (int i = 0; i < group.getChildCount(); i++)
                collectCards(group.getChildAt(i), width, dp, menus, rows, depth + 1);
            if (menuSize(v.getWidth(), v.getHeight(), width, dp) && actionStack(group, dp, 0)) {
                // Prefer the enclosing painted card over its individual action rows.
                if (v.getBackground() != null) menus.add(0, v);
                else menus.add(v);
            }
        }
        if (v.getWidth() >= .86f * width && v.getHeight() <= 320 * dp
                && (v instanceof ImageView || v.getBackground() != null || v instanceof ViewGroup)) {
            if (v instanceof ImageView || v.getBackground() != null) rows.add(0, v);
            else rows.add(v);
        }
    }

    static boolean rightMenu(int screen, int x, int width, int height, int y, int anchor, float dp) {
        return screen > 0 && width >= screen * .26f && width <= screen * .72f
                && Math.abs(x + width - screen) <= 24 * dp && Math.abs(y - anchor) <= 48 * dp
                && height >= 96 * dp;
    }

    static boolean analysisMenu(int screen, int x, int width, int height, int y, int anchor, float dp) {
        return screen > 0 && Math.abs(x) <= 12 * dp && width >= screen * .48f
                && width <= screen * .72f && Math.abs(y - anchor) <= 24 * dp
                && height >= 96 * dp && height <= 256 * dp;
    }

    private static final java.util.Set<View> popupRoots = java.util.Collections.newSetFromMap(new WeakHashMap<>());

    @android.annotation.SuppressLint("DiscouragedApi")
    private static void profileWindow(View decor, View root) {
        if (decor == root || !on() || !decor.isShown() || !root.isAttachedToWindow() || !root.isShown()
                || popupRoots.contains(root) || !(root.getLayoutParams() instanceof WindowManager.LayoutParams lp)
                || IgColorRemapEngine.isModuleUiView(root)) return;
        if (android.os.SystemClock.uptimeMillis() <= commentMenuUntil
                && root.getWidth() >= decor.getWidth() * .9f
                && decor.getWindowToken() != null && decor.getWindowToken().equals(root.getApplicationWindowToken())) {
            styleCommentPopup(decor, root);
            return;
        }
        if (lp.type != WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
                && lp.type != WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL
                || lp.token == null || !lp.token.equals(decor.getWindowToken())) return;
        if (root.getWidth() >= decor.getWidth() * .9f) {
            styleCommentPopup(decor, root);
            return;
        }
        int id = decor.getResources().getIdentifier("profile_action_bar", "id", decor.getContext().getPackageName());
        View bar = id == 0 ? null : decor.findViewById(id);
        if (bar == null || !bar.isShown() || !bar.getGlobalVisibleRect(new Rect())) return;
        int[] xy = new int[2];
        bar.getLocationOnScreen(xy);
        int anchor = xy[1] + bar.getHeight();
        decor.getLocationOnScreen(xy);
        int left = xy[0];
        root.getLocationOnScreen(xy);
        float density = root.getResources().getDisplayMetrics().density;
        boolean analysis = analysisMenu(decor.getWidth(), xy[0] - left, root.getWidth(), root.getHeight(), xy[1], anchor, density);
        if (!analysis && (!rightMenu(decor.getWidth(), xy[0] - left, root.getWidth(), root.getHeight(), xy[1], anchor, density)
                || notAMenu(root, 0))) return;
        stylePopupCard(decor, root, bar);
    }

    // A comment popup spans the window. Only its two raised surfaces get glass.
    private static void styleCommentPopup(View decor, View root) {
        if (IgColorRemapEngine.isModuleUiView(root)) return;
        if (contextMenuItemId == -1)
            contextMenuItemId = root.getResources().getIdentifier("context_menu_item", "id", root.getContext().getPackageName());
        View item = contextMenuItemId > 0 ? root.findViewById(contextMenuItemId) : null;
        if (item == null && android.os.SystemClock.uptimeMillis() > commentMenuUntil) return;
        float dp = root.getResources().getDisplayMetrics().density;
        View menu = findCard(root, item, root.getWidth(), dp, null, 0);
        if (menu == null) return;
        int[] loc = new int[2];
        menu.getLocationOnScreen(loc);
        Rect bounds = new Rect(loc[0], loc[1], loc[0] + menu.getWidth(), loc[1] + menu.getHeight());
        View row = findCard(root, null, root.getWidth(), dp, bounds, 0);
        if (row == null && item == null) return;
        stylePopupCard(decor, menu, row == null ? root : row, true);
        if (row != null) stylePopupCard(decor, row, menu, true);
    }

    static boolean adjacent(int top, int bottom, int menuTop, int menuBottom, float dp) {
        int gap = Math.max(menuTop - bottom, top - menuBottom);
        return gap >= -4 * dp && gap <= 32 * dp;
    }

    private static View findCard(View v, View item, int width, float dp, Rect menu, int depth) {
        if (depth > 14 || v.getVisibility() != View.VISIBLE || v.getWidth() < width * .2f
                || v.getHeight() < 28 * dp) return null;
        if (v instanceof ImageView && menu == null) return null;
        boolean candidate = menu == null
                ? v.getWidth() < width * .86f && v.getHeight() >= 72 * dp
                    && (item == null || GlassTopBarHook.inside(item, v))
                : v.getWidth() >= width * .86f;
        Drawable bg = v.getBackground();
        if (candidate && menu != null && (v instanceof ImageView || bg instanceof BitmapDrawable)) {
            int[] pos = new int[2];
            v.getLocationOnScreen(pos);
            if (adjacent(pos[1], pos[1] + v.getHeight(), menu.top, menu.bottom, dp)) return v;
        }
        if (candidate && bg != null && !(bg instanceof BitmapDrawable)) {
            int color = fillColor(bg);
            if (color == 0 && !(bg instanceof MenuGlass)) color = sampleColor(bg, v.getWidth(), v.getHeight());
            int hi = Math.max(Color.red(color), Math.max(Color.green(color), Color.blue(color)));
            int lo = Math.min(Color.red(color), Math.min(Color.green(color), Color.blue(color)));
            if (bg instanceof MenuGlass || (Color.alpha(color) >= 160 && hi - lo <= 48)) {
                if (menu == null) return v;
                int[] pos = new int[2];
                v.getLocationOnScreen(pos);
                if (adjacent(pos[1], pos[1] + v.getHeight(), menu.top, menu.bottom, dp)) return v;
            }
        }
        if (candidate && menu == null && item != null && v.getHeight() > item.getHeight()
                && v instanceof ViewGroup && v.getWidth() >= item.getWidth()) return v;
        if (v instanceof ViewGroup g) {
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View found = findCard(g.getChildAt(i), item, width, dp, menu, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    // The lifted comment may be a flat snapshot. Only key out a dominant
    // neutral fill on a private copy. Leave the host's bitmap untouched.
    static int neutralFill(int[] pixels) {
        int candidate = 0, votes = 0;
        for (int pixel : pixels) {
            if (votes == 0) candidate = pixel;
            votes += candidate == pixel ? 1 : -1;
        }
        int r = (candidate >>> 16) & 255, g = (candidate >>> 8) & 255, b = candidate & 255;
        if ((candidate >>> 24) < 230 || Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 32)
            return 0;
        int matches = 0;
        for (int pixel : pixels) if (pixel == candidate) matches++;
        return matches > pixels.length / 2 ? candidate : 0;
    }

    private static BitmapDrawable cutout(BitmapDrawable source, View host) {
        Bitmap bitmap = source.getBitmap();
        if (bitmap == null || bitmap.isRecycled() || (long) bitmap.getWidth() * bitmap.getHeight() > 2000000L)
            return null;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        Bitmap copy = bitmap.copy(Bitmap.Config.ARGB_8888, true);
        if (copy == null) return null;
        int[] pixels = new int[w * h];
        copy.getPixels(pixels, 0, w, 0, 0, w, h);
        int fill = neutralFill(pixels);
        if (fill == 0) {
            copy.recycle();
            return null;
        }
        for (int i = 0; i < pixels.length; i++) if (pixels[i] == fill) pixels[i] = 0;
        copy.setHasAlpha(true);
        copy.setPixels(pixels, 0, w, 0, 0, w, h);
        return new BitmapDrawable(host.getResources(), copy);
    }

    private static void clearSelectionImage(View v, int width, int depth) {
        if (depth > 6 || v.getWidth() < width * .86f || !v.isShown()) return;
        if (v instanceof ImageView image && image.getDrawable() instanceof BitmapDrawable original) {
            BitmapDrawable replacement = cutout(original, image);
            if (replacement == null) return;
            image.setImageDrawable(replacement);
            image.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {}
                @Override public void onViewDetachedFromWindow(View view) {
                    image.removeOnAttachStateChangeListener(this);
                    if (image.getDrawable() == replacement) image.setImageDrawable(original);
                }
            });
        } else if (v instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++)
                clearSelectionImage(group.getChildAt(i), width, depth + 1);
        }
    }

    private static void stylePopupCard(View decor, View root, View bar) {
        stylePopupCard(decor, root, bar, false);
    }

    private static void stylePopupCard(View decor, View root, View bar, boolean comment) {
        if (popupRoots.contains(root)) return;
        float density = root.getResources().getDisplayMetrics().density;
        Drawable original = root.getBackground();
        int color = fillColor(original);
        if (Color.alpha(color) < 200) color = 0xff20252b;
        float radius = root == root.getRootView() ? 16f * density : radiusOf(original, root, density);
        MenuGlass glass = new MenuGlass(color, radius, original, density);
        glass.comment = comment;
        if (original instanceof BitmapDrawable snapshot) {
            glass.selection = cutout(snapshot, root);
            if (glass.selection == null) return;
        }
        if (comment && root.getWidth() >= decor.getWidth() * .86f) clearSelectionImage(root, root.getWidth(), 0);
        Map<View,Drawable> fills = new WeakHashMap<>();
        popupRoots.add(root);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                popupRoots.remove(v);
                if (v.getBackground() == glass) v.setBackground(original);
                for (Map.Entry<View,Drawable> e : fills.entrySet()) {
                    View child = e.getKey();
                    if (child != null && child.getBackground() == null) child.setBackground(e.getValue());
                }
            }
        });
        View content = decor.findViewById(android.R.id.content);
        if (content != null && decor != root.getRootView()) glass.profileSource(root, content);
        else if (decor == root.getRootView()) localGlass(glass, root, decor, color, density);
        root.setBackground(glass);
        clearPopupFills(root, root.getWidth(), fills, 0);
        GlassProbe.record("menu", root, bar);
        if (glass.profile == null && root == root.getRootView()) attachBlur(root, glass);
        root.postDelayed(() -> {
            if (root.isAttachedToWindow() && root.getBackground() == glass) root.invalidate();
        }, 280);
    }

    private static void clearPopupFills(View v, int width, Map<View,Drawable> fills, int depth) {
        if (!(v instanceof ViewGroup group) || depth > 12) return;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getWidth() < width * .72f || child.getVisibility() != View.VISIBLE) continue;
            Drawable bg = child.getBackground();
            if (bg != null && !(bg instanceof android.graphics.drawable.BitmapDrawable)
                    && !(child instanceof android.widget.ImageView)) {
                int color = fillColor(bg);
                if (color == 0 && !(bg instanceof MenuGlass))
                    color = sampleColor(bg, child.getWidth(), child.getHeight());
                int hi = Math.max(Color.red(color), Math.max(Color.green(color), Color.blue(color)));
                int lo = Math.min(Color.red(color), Math.min(Color.green(color), Color.blue(color)));
                if (bg instanceof MenuGlass || (Color.alpha(color) >= 200 && hi - lo < 42)) {
                    fills.put(child, bg);
                    child.setBackground(null);
                }
            }
            clearPopupFills(child, width, fills, depth + 1);
        }
    }

    private static void styleInWindowContextMenu(View decor) {
        if (contextMenuItemId == -1) {
            contextMenuItemId = decor.getResources().getIdentifier("context_menu_item", "id", decor.getContext().getPackageName());
        }
        if (contextMenuItemId == 0) return;
        View item = decor.findViewById(contextMenuItemId);
        if (item == null || !item.isShown() || item.getWidth() <= 0) return;
        int decorW = decor.getWidth(), decorH = decor.getHeight();
        if (decorW <= 0 || decorH <= 0) return;
        // Walk up to the floating card container holding context_menu_item rows inside MainTabActivity.
        View card = null;
        View fallback = null;
        for (View v = item.getParent() instanceof View p ? p : null; v != null && v != decor;
             v = v.getParent() instanceof View p ? p : null) {
            if (v.getWidth() >= decorW * 0.90f || v.getHeight() >= decorH * 0.85f) break;
            if (v.getBackground() instanceof MenuGlass) {
                if (android.os.SystemClock.uptimeMillis() <= commentMenuUntil)
                    styleAdjacentSelection(decor, v, v.getResources().getDisplayMetrics().density);
                return;
            }
            if (v.getHeight() > item.getHeight() && v.getWidth() >= item.getWidth()) fallback = v;
            if (v.getBackground() != null) card = v;
        }
        if (card == null) card = fallback;
        if (card == null || card.getBackground() instanceof MenuGlass) return;
        float density = card.getResources().getDisplayMetrics().density;
        Drawable orig = card.getBackground();
        int color = fillColor(orig);
        if (color == 0 && orig != null) color = sampleColor(orig, Math.max(64, card.getWidth()), Math.max(64, card.getHeight()));
        if (Color.alpha(color) == 0) color = 0xFF262626;
        MenuGlass g = new MenuGlass(color, radiusOf(orig, card, density), orig, density);
        if (android.os.SystemClock.uptimeMillis() <= commentMenuUntil) {
            styleAdjacentSelection(decor, card, density);
        }
        localGlass(g, card, decor, color, density);
        card.setBackground(g);
        if (card.getOutlineProvider() == ViewOutlineProvider.BACKGROUND) card.setClipToOutline(true);
        clearInner(card, color, card.getWidth(), 0);
    }

    private static void styleAdjacentSelection(View decor, View card, float density) {
        int[] xy = new int[2];
        card.getLocationOnScreen(xy);
        Rect area = new Rect(xy[0], xy[1], xy[0] + card.getWidth(), xy[1] + card.getHeight());
        for (View v = card; v.getParent() instanceof ViewGroup parent && parent != decor; v = parent) {
            if (parent.getWidth() < decor.getWidth() * .86f) continue;
            View row = findCard(parent, null, decor.getWidth(), density, area, 0);
            if (row != null) {
                stylePopupCard(decor, row, card, true);
                return;
            }
            if (parent.getHeight() > decor.getHeight() * .8f) return;
        }
    }

    private static void localGlass(MenuGlass g, View card, View decor, int color, float density) {
        View branch = card;
        while (branch.getParent() instanceof ViewGroup parent && parent != decor
                && parent.indexOfChild(branch) == 0) branch = parent;
        if (branch.getParent() instanceof ViewGroup parent && parent.indexOfChild(branch) > 0) {
            g.local = new GlassTopBarHook.TopGlass(card, branch, null, color, null, density, GlassConfig.Surface.SHEETS);
            g.local.gate = g::on;
            g.local.hideWhenNested = true;
            g.local.fadeFraction = 0f;
        }
        GlassProbe.record("menu", card, branch);
    }

    private static void inspectShown(View shown) {
        for (View decor : new java.util.ArrayList<>(watchedDecor)) {
            if (decor != null) try { profileWindow(decor, shown.getRootView()); }
            catch (Throwable ignored) {}
        }
    }

    private static void install() {
        if (installed) return;
        synchronized (GlassMenuHook.class) {
            if (installed) return;
            installed = true;
        }
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (!on() || !(param.thisObject instanceof PopupWindow pw)) return;
                try {
                    if (!pw.isShowing()) prepare(pw);
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "⚠️ prepare: " + t);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (!on() || !(param.thisObject instanceof PopupWindow pw)) return;
                try {
                    View shown = pw.getContentView();
                    if (shown != null && pw.isShowing()) shown.postOnAnimation(() -> {
                        if (!on() || !pw.isShowing() || !shown.isAttachedToWindow()) return;
                        if (!shown.isLaidOut()) {
                            shown.postDelayed(() -> {
                                if (pw.isShowing() && shown.isAttachedToWindow()) inspectShown(shown);
                            }, 100);
                            return;
                        }
                        inspectShown(shown);
                    });
                    MenuGlass g;
                    synchronized (styled) { g = styled.get(pw); }
                    if (g != null && pw.isShowing()) {
                        attachBlur(pw, g);
                        View content = pw.getContentView();
                        if (g.blur == null && content != null) content.post(() -> {
                            if (!on() || !pw.isShowing() || g.blur != null) return;
                            try { attachBlur(pw, g); } catch (Throwable ignored) { /* use readable tint */ }
                        });
                    }
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "⚠️ blur: " + t);
                }
            }
        };
        int n = 0;
        try {
            XposedHelpers.findAndHookMethod(PopupWindow.class, "showAsDropDown",
                    View.class, int.class, int.class, int.class, hook);
            n++;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ showAsDropDown hook: " + t);
        }
        try {
            XposedHelpers.findAndHookMethod(PopupWindow.class, "showAtLocation",
                    View.class, int.class, int.class, int.class, hook);
            n++;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ showAtLocation hook: " + t);
        }
        ModuleLog.line(TAG + "pop-up hooks " + n + "/2");
    }

    /** Swaps a plain menu fill for the glass background. Never throws into the popup's show. */
    static void profileCard(PopupWindow popup, View card, int color, float radius, float density) {
        if (!on() || card.getBackground() == null) return;
        MenuGlass glass = new MenuGlass(color, radius, card.getBackground(), density);
        card.setBackground(glass);
        card.post(() -> {
            if (!card.isAttachedToWindow() || card.getBackground() != glass || !on()) return;
            for (View decor : new java.util.ArrayList<>(watchedDecor)) {
                if (decor == null || !decor.isShown() || decor.getWindowToken() == null
                        || !decor.getWindowToken().equals(card.getApplicationWindowToken())) continue;
                View content = decor.findViewById(android.R.id.content);
                if (content == null || content.getRootView() == card.getRootView()) continue;
                glass.profileSource(card, content);
                card.invalidate();
                GlassProbe.record("menu", card, content);
                break;
            }
        });
        remember(popup, glass);
        if (popup.isShowing()) card.post(() -> {
            if (popup.isShowing() && card.getBackground() == glass && on()) {
                try { attachBlur(popup, glass); } catch (Throwable ignored) {}
            }
        });
    }

    private static void prepare(PopupWindow pw) {
        synchronized (styled) { if (styled.containsKey(pw)) return; }
        View content = pw.getContentView();
        if (content == null) return;
        if (IgColorRemapEngine.isModuleUiView(content) || content.getClass().getName().startsWith("ps.reso.")) return;
        if (content.getBackground() instanceof MenuGlass || pw.getBackground() instanceof MenuGlass) return;
        // Full-width pop-ups are overlays/cards (story stickers, previews), not menus.
        if (pw.getWidth() == ViewGroup.LayoutParams.MATCH_PARENT) return;
        if (notAMenu(content, 0)) return;

        float density = content.getResources().getDisplayMetrics().density;
        Drawable pbg = pw.getBackground();
        int pc = fillColor(pbg);
        if (pc != 0 && Color.alpha(pc) > 0) {
            MenuGlass g = new MenuGlass(pc, radiusOf(pbg, null, density), pbg, density);
            pw.setBackgroundDrawable(g);
            remember(pw, g);
            return;
        }
        View carrier = findCarrier(content, 0);
        int color = carrier == null ? 0 : fillColor(carrier.getBackground());
        if (carrier == null && !pw.getClass().getName().startsWith("android.")
                && content.getBackground() != null) {
            // Instagram's own context menu (IgdsContextMenu) paints its fill with a custom
            // drawable: read the colour from its middle instead.
            // Not laid out yet when the pop-up opens: the middle of a fill is the same at any size.
            int sw = content.getWidth() > 0 ? content.getWidth() : 400;
            int sh = content.getHeight() > 0 ? content.getHeight() : 400;
            int c = sampleColor(content.getBackground(), sw, sh);
            if (Color.alpha(c) > 0) { carrier = content; color = c; }
        }
        if (carrier == null) {
            if (skipLogs < 3) {
                skipLogs++;
                Drawable b = content.getBackground();
                ModuleLog.line(TAG + "pop-up left as is (" + content.getClass().getSimpleName() + " bg="
                        + (b == null ? "-" : b.getClass().getSimpleName())
                        + " popup bg=" + (pbg == null ? "-" : pbg.getClass().getSimpleName()) + ")");
            }
            return;
        }
        Drawable orig = carrier.getBackground();
        MenuGlass g = new MenuGlass(color, radiusOf(orig, carrier, density), orig, density);
        carrier.setBackground(g);
        if (carrier.getOutlineProvider() == ViewOutlineProvider.BACKGROUND) carrier.setClipToOutline(true);
        final View box = carrier;
        final int base = color;
        carrier.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            if (on() && view.getBackground() == g) clearInner(box, base, box.getWidth(), 0);
        });
        remember(pw, g);
    }

    private static View findCarrier(View v, int depth) {
        if (v == null || depth > 4) return null;
        int c = fillColor(v.getBackground());
        if (c != 0 && Color.alpha(c) > 0) return v;
        if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findCarrier(g.getChildAt(i), depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void remember(PopupWindow pw, MenuGlass g) {
        synchronized (styled) { styled.put(pw, g); }
        if (!styledLogged) {
            styledLogged = true;
            ModuleLog.line(TAG + "✅ glass on pop-up " + pw.getClass().getName());
        }
    }

    /** Tooltips, nux bubbles and pop-ups holding a video are left alone. */
    private static boolean notAMenu(View v, int depth) {
        if (v instanceof SurfaceView || v instanceof TextureView) return true;
        String cls = v.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        if (cls.contains("tooltip") || cls.contains("nux") || cls.contains("bubble")) return true;
        if (v.getId() != View.NO_ID) {
            try {
                String id = v.getResources().getResourceEntryName(v.getId());
                if (id.contains("tooltip") || id.contains("nux")) return true;
                // A tooltip's pointer sits right next to its bubble, not inside a menu row.
                if (depth <= 1 && id.contains("arrow")) return true;
            } catch (Throwable ignored) {}
        }
        if (depth >= 4 || !(v instanceof ViewGroup g)) return false;
        int n = Math.min(g.getChildCount(), 24);
        for (int i = 0; i < n; i++) if (notAMenu(g.getChildAt(i), depth + 1)) return true;
        return false;
    }

    /** Rows that repeat the menu's own fill would hide the glass: drop those fills. */
    private static void clearInner(View v, int color, int width, int depth) {
        if (!(v instanceof ViewGroup g) || depth > 4 || width <= 0) return;
        int c0 = color | 0xFF000000;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getWidth() < width * 0.9f) continue;
            int c = fillColor(ch.getBackground());
            if (c != 0 && (c | 0xFF000000) == c0) ch.setBackground(null);
            clearInner(ch, color, width, depth + 1);
        }
    }

    /** Adds the window's own background blur (cross-window blur, Android 12+) under the glass. */
    @android.annotation.SuppressLint("NewApi") // only while on() (Android 12+)
    private static void attachBlur(PopupWindow pw, MenuGlass g) {
        attachBlur(pw.getContentView(), g);
    }

    @android.annotation.SuppressLint("NewApi")
    private static void attachBlur(View content, MenuGlass g) {
        if (content == null || g.blur != null) return;
        Context ctx = content.getContext();
        WindowManager wm = ctx.getSystemService(WindowManager.class);
        if (wm == null) return;
        View root = content.getRootView();
        Object vri = root != null ? root.getParent() : null;
        if (vri == null) return;
        Drawable bbd = null;
        if (!createBlurFailed) {
            try {
                if (createBlur == null) {
                    createBlur = vri.getClass().getMethod("createBackgroundBlurDrawable");
                    createBlur.setAccessible(true);
                }
                bbd = (Drawable) createBlur.invoke(vri);
            } catch (Throwable t) {
                createBlurFailed = true;
                if (!noBlurLogged) {
                    noBlurLogged = true;
                    ModuleLog.error(TAG + "window blur not reachable, frosted tint only: " + t);
                }
            }
        }
        if (bbd == null) return;
        g.setBlur(bbd, wm.isCrossWindowBlurEnabled());
        Consumer<Boolean> listener = enabled -> g.setBlurEnabled(Boolean.TRUE.equals(enabled), content);
        try {
            wm.addCrossWindowBlurEnabledListener(ctx.getMainExecutor(), listener);
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {}
                @Override public void onViewDetachedFromWindow(View view) {
                    view.removeOnAttachStateChangeListener(this);
                    try { wm.removeCrossWindowBlurEnabledListener(listener); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
        content.invalidate();
        if (!blurLogged) {
            blurLogged = true;
            ModuleLog.line(TAG + "window blur under pop-ups (cross-window blur "
                    + (wm.isCrossWindowBlurEnabled() ? "on" : "off") + ")");
        }
    }

    @android.annotation.SuppressLint("NewApi") // only while on() (Android 12+)
    static int fillColor(Drawable d) {
        if (d instanceof InsetDrawable id && id.getDrawable() != null) d = id.getDrawable();
        int c = 0;
        if (d instanceof ColorDrawable cd) c = cd.getColor();
        else if (d instanceof GradientDrawable gd && gd.getColor() != null) c = gd.getColor().getDefaultColor();
        if (c == 0 || d == null) return c;
        // Dark menus tint a light shape with a colour filter (SRC_IN): the filter is the fill.
        ColorFilter f = d.getColorFilter();
        if (f instanceof BlendModeColorFilter bf) return (bf.getColor() & 0x00FFFFFF) | (c & 0xFF000000);
        if (f instanceof PorterDuffColorFilter pf) {
            try {
                Method m = PorterDuffColorFilter.class.getDeclaredMethod("getColor");
                m.setAccessible(true);
                return (((Integer) m.invoke(pf)) & 0x00FFFFFF) | (c & 0xFF000000);
            } catch (Throwable t) {
                return 0;
            }
        }
        if (f != null) return 0;
        return c;
    }

    /** The colour in the middle of {@code d} drawn at {@code w x h} (one pixel, once per pop-up). */
    static int sampleColor(Drawable d, int w, int h) {
        android.graphics.Rect old = new android.graphics.Rect(d.getBounds());
        try {
            android.graphics.Bitmap px = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(px);
            c.translate(-w / 2f, -h / 2f);
            d.setBounds(0, 0, w, h);
            d.draw(c);
            int color = px.getPixel(0, 0);
            px.recycle();
            return color;
        } catch (Throwable t) {
            return 0;
        } finally {
            d.setBounds(old);
        }
    }

    private static float radiusOf(Drawable d, View v, float density) {
        if (d instanceof InsetDrawable id && id.getDrawable() != null) d = id.getDrawable();
        if (d instanceof GradientDrawable gd) {
            try {
                float[] radii = gd.getCornerRadii();
                if (radii != null && radii.length > 0 && radii[0] > 0) return radii[0];
            } catch (Throwable ignored) {}
            try { if (gd.getCornerRadius() > 0) return gd.getCornerRadius(); } catch (Throwable ignored) {}
        }
        return 14f * density;
    }

    /** Glass background of one pop-up menu, wired live to {@link GlassConfig.Surface#SHEETS}. */
    static volatile String lastBlur = "not drawn";
    static final class MenuGlass extends Drawable {
        final int color;
        private final float radius, density;
        private final Drawable original;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        Drawable blur, selection;
        private boolean blurEnabled;
        private GlassTopBarHook.TopGlass local;
        private GlassSheetHook.SheetGlass profile;

        void profileSource(View host, View content) {
            profile = new GlassSheetHook.SheetGlass(host, color, radius, original, density);
            profile.commentPopup = comment;
            profile.popupPage = new java.lang.ref.WeakReference<>(content);
            profile.setBounds(getBounds());
        }
        private final android.graphics.Path mask = new android.graphics.Path();
        private Method setRadius, setCorner;
        private int lastBlurPx = -1;

        MenuGlass(int color, float radius, Drawable original, float density) {
            this.color = color;
            this.radius = radius;
            this.original = original;
            this.density = density;
        }

        void setBlur(Drawable d, boolean enabled) {
            blur = d;
            blurEnabled = enabled;
            try {
                setRadius = d.getClass().getMethod("setBlurRadius", int.class);
                setCorner = d.getClass().getMethod("setCornerRadius", float.class);
                setCorner.invoke(d, radius);
                d.setBounds(getBounds());
            } catch (Throwable t) {
                blur = null;
                ModuleLog.error(TAG + "window blur drawable unusable: " + t);
            }
        }

        void setBlurEnabled(boolean enabled, View v) {
            if (enabled == blurEnabled) return;
            blurEnabled = enabled;
            if (v != null && v.isAttachedToWindow()) v.invalidate();
        }

        private boolean comment;
        private boolean on() { return GlassMenuHook.on() || comment && GlassSheetHook.on(); }

        @Override
        protected void onBoundsChange(Rect b) {
            if (original != null) original.setBounds(b);
            if (local != null) local.setBounds(b);
            if (profile != null) profile.setBounds(b);
            if (selection != null) selection.setBounds(b);
            if (blur != null) blur.setBounds(b);
        }

        @Override
        public void getOutline(Outline outline) {
            if (!on()) {
                if (original != null) original.getOutline(outline);
                return;
            }
            Rect b = getBounds();
            outline.setRoundRect(b.left, b.top, b.right, b.bottom, radius);
            // The elevation shadow would show through the see-through glass as a dark blob.
            outline.setAlpha(0f);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (!on() || b.isEmpty()) {
                if (original != null) original.draw(c);
                return;
            }
            try {
                if (profile != null) {
                    profile.draw(c);
                    if (selection != null) selection.draw(c);
                    return;
                }
                int base = color;
                if (IgThemeEngine.isActive()) {
                    try { base = IgColorRemapEngine.remap(base); } catch (Throwable ignored) {}
                }
                GlassConfig.Params p = GlassConfig.resolve(GlassConfig.Surface.SHEETS);
                boolean dark = GlassLook.luminance(base) < 0.5f;
                int tintRgb = GlassLook.resolveTintColor(base, dark, p);
                boolean solid = p.style == GlassConfig.Style.SOLID;
                boolean blurred = false;
                if (local != null && !solid && c.isHardwareAccelerated() && p.blur > 0) {
                    int save = c.save();
                    try {
                        mask.rewind();
                        mask.addRoundRect(b.left, b.top, b.right, b.bottom, radius, radius, android.graphics.Path.Direction.CW);
                        c.clipPath(mask);
                        local.draw(c);
                    } finally { c.restoreToCount(save); }
                    blurred = true;
                }
                if (!solid && blur != null && blurEnabled && p.blur > 0) {
                    int px = Math.max(1, Math.round(Math.min(36f, p.blurDp() + 8f) * density));
                    if (px != lastBlurPx) {
                        setRadius.invoke(blur, px);
                        lastBlurPx = px;
                    }
                    if (c.isHardwareAccelerated() && !blur.getBounds().isEmpty()) {
                        blur.draw(c);
                        blurred = true;
                    }
                }
                rect.set(b);
                float a = Math.min(solid ? 1f : 0.95f, p.tintAlpha(dark, blurred || solid) + GlassLook.textLift(p));
                lastBlur = solid ? "solid" : blurred ? "window blur drawn" : "tint fallback";
                if (!solid) a = Math.max(a, blurred ? .42f : (dark ? .62f : .72f));
                fill.setColor((tintRgb & 0x00FFFFFF) | (Math.round(255 * a) << 24));
                c.drawRoundRect(rect, radius, radius, fill);
                if (p.glassGlow > 0 && !solid) GlassLook.glow(c, rect, Math.max(radius, 1f), density, dark, p);
                if (p.edgeHighlight > 0) GlassLook.rim(c, rect, Math.max(radius, 1f), density, dark, p);
                if (selection != null) selection.draw(c);
            } catch (Throwable t) {
                blur = null;
                if (original != null) original.draw(c);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
