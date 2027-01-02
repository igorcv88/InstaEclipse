package ps.reso.instaeclipse.mods.media;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.feature.FeatureCatalog;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.ui.ResIds;

/**
 * Download buttons right on the screen, next to Instagram's own buttons (setting
 * {@link #KEY}).
 *
 * <p><b>Stories:</b> after {@code ReelViewerItemBinder.bindView} (a static method taking the
 * {@code ReelItem} and the item's view holder; X.0Ic1.A02 on 459) a download icon goes into the
 * story's header, left of its "..." menu ({@code header_menu_button}). The holder is reused for
 * the next story, so the button always downloads the item it was bound to last.
 *
 * <p>The approach (where the buttons go, which icons) follows what MyInsta does; the code is ours.
 */
public final class InlineDownloadButtons {

    public static final String KEY = "download_buttons";
    private static final String TAG = "(InstaEclipse | DownloadButtons) ";
    private static final String STORY_TAG = "ie_story_download";

    /** Per holder class: the View field whose tree holds the story footer (null = none). */
    private static final Map<Class<?>, List<Field>> VIEW_FIELDS = new ConcurrentHashMap<>();

    private InlineDownloadButtons() {}

    public static void install(DexKitBridge bridge, ClassLoader cl) {
        installStories(bridge, cl);
        ProfileSelect.install(cl);
        PostReelDownloadButtons.install(bridge, cl);
        ViewOnceDownloadButton.install(bridge, cl);
    }

    static boolean on() {
        return FeatureCatalog.on(KEY);
    }

    // ---- Stories ------------------------------------------------------------

    private static void installStories(DexKitBridge bridge, ClassLoader cl) {
        Class<?> reelItem;
        try {
            reelItem = cl.loadClass("com.instagram.model.reels.ReelItem");
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ ReelItem class missing");
            return;
        }
        int hooked = 0;
        try {
            for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                    MethodMatcher.create().usingStrings("ReelViewerItemBinder.bindView")))) {
                if (!md.isMethod()) continue;
                Method m = md.getMethodInstance(cl);

                int itemArg = -1;
                Class<?>[] types = m.getParameterTypes();
                for (int i = 0; i < types.length; i++) if (types[i] == reelItem) itemArg = i;
                if (itemArg < 0) continue;
                final int ia = itemArg;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                    ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                        if (!on()) return;
                        try {
                            bindStory(param.args, ia);
                        } catch (Throwable t) {
                            ModuleLog.error(TAG + "story bind: " + t);
                        }
                    }
                });
                hooked++;
                ModuleLog.line(TAG + "story binder " + m.getDeclaringClass().getName() + "." + m.getName());
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ story binder query: " + t);
        }
        if (hooked > 0) FeatureStatusTracker.setHooked("InlineDownloadButtons");
        else FeatureStatusTracker.setMissing("InlineDownloadButtons", "the story viewer was not found in this Instagram version");
    }

    /** Holders bound without a menu yet, and the story each one shows. */
    private static final Map<Object, StoryBinding> WAITING = new java.util.WeakHashMap<>();

    private static volatile String headerState = "no bind";
    static String headerStatus() { return "story header: " + (on() ? headerState : "off"); }

    private static void bindStory(Object[] args, int itemArg) {
        headerState = "waiting for header";
        for (Object arg : args) if (arg != null) WAITING.remove(arg);
        Object item = args[itemArg];
        if (item == null) return;
        // 460: bind only within the ReelViewGroup owned by this binder's holder.
        for (Object arg : args) {
            if (arg != null && arg.getClass().getName().equals("X.0Gzi")) {
                try {
                    Field root = arg.getClass().getDeclaredField("A1U");
                    Field current = arg.getClass().getDeclaredField("A03");
                    if (!root.getType().getName().equals("com.instagram.reels.viewer.common.ReelViewGroup")
                            || !current.getType().isInstance(item)) continue;
                    root.setAccessible(true);
                    current.setAccessible(true);
                    View card = (View) root.get(arg);
                    if (card == null) return;
                    StoryBinding binding = new StoryBinding(arg, current, item);
                    if (!fromHeader(card, binding)) retryHeader(arg, card, binding);
                    return;
                } catch (ReflectiveOperationException ignored) {
                    // Other builds use the generic holder lookup below.
                }
            }
        }
        if (placedStory(args, itemArg)) return;
        for (int i = 0; i < args.length; i++) {
            Object holder = args[i];
            if (i == itemArg || holder == null || (!(holder instanceof View) && viewFields(holder.getClass()).isEmpty())) continue;
            retryHeader(holder, null, new StoryBinding(holder, null, item));
            return;
        }
    }

    static final class StoryBinding {
        final WeakReference<Object> holder, item;
        final Field current;

        StoryBinding(Object holder, Field current, Object item) {
            this.holder = new WeakReference<>(holder);
            this.item = new WeakReference<>(item);
            this.current = current;
        }

        Object resolve() {
            Object owner = holder.get(), expected = item.get();
            if (owner == null || expected == null) return null;
            try {
                return current == null || current.get(owner) == expected ? expected : null;
            } catch (IllegalAccessException ignored) {
                return null;
            }
        }
    }

    private static void retryHeader(Object holder, View card, StoryBinding binding) {
        WAITING.put(holder, binding);
        WeakReference<View> root = new WeakReference<>(card);
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        for (int delay : new int[]{16, 80, 240, 600}) main.postDelayed(() -> {
            Object owner = binding.holder.get();
            if (owner == null || WAITING.get(owner) != binding) return;
            try {
                Object item = binding.resolve();
                View view = root.get();
                boolean done = !on() || item == null || (binding.current != null
                        ? view == null || fromHeader(view, binding)
                        : placedStory(new Object[]{owner, item}, 1));
                if (done || delay == 600) WAITING.remove(owner);
                if (!done && delay == 600) headerState = "no header menu";
            } catch (Throwable t) {
                WAITING.remove(owner);
                ModuleLog.error(TAG + "story bind: " + t.getClass().getSimpleName());
            }
        }, delay);
    }

    /** False when no menu was found in the item's header. */
    private static boolean placedStory(Object[] args, int itemArg) {
        Object item = args[itemArg];
        for (int i = 0; i < args.length; i++) {
            if (i == itemArg || args[i] == null) continue;
            StoryBinding binding = new StoryBinding(args[i], null, item);
            if (args[i] instanceof View direct && fromHeader(direct, binding)) return true;
            for (Field f : viewFields(args[i].getClass())) {
                View root;
                try {
                    root = (View) f.get(args[i]);
                } catch (Throwable t) {
                    continue;
                }
                if (root != null && fromHeader(root, binding)) return true;
            }
        }
        return false;
    }

    /** View fields of a holder class (own and inherited), cached. */
    private static List<Field> viewFields(Class<?> c) {
        List<Field> cached = VIEW_FIELDS.get(c);
        if (cached != null) return cached;
        List<Field> out = new ArrayList<>();
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            if (k.getName().startsWith("android.") || k.getName().startsWith("java.")) break;
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !View.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    out.add(f);
                } catch (Throwable ignored) {}
            }
        }
        VIEW_FIELDS.put(c, out);
        return out;
    }

    private static boolean fromHeader(View root, StoryBinding binding) {
        int id = ResIds.id(root.getContext(), "header_menu_button");
        int extras = ResIds.id(root.getContext(), "reel_header_extras_container");
        int group = ResIds.id(root.getContext(), "reel_view_group");
        int header = ResIds.id(root.getContext(), "reel_viewer_header_container");
        int content = ResIds.id(root.getContext(), "reel_viewer_content_layout");
        int mediaBox = ResIds.id(root.getContext(), "reel_viewer_media_layout");
        View scope = root;
        for (int i = 0; i < 9 && scope != null; i++) {
            if (i == 0 || scope.getId() == content || scope.getId() == mediaBox || (group != 0 && scope.getId() == group) || (header != 0 && scope.getId() == header)) {
                if (scope.getClass().getName().contains("ViewPager")) return false;
                View menu = id == 0 ? null : scope.findViewById(id);
                if (menu == null && extras != 0 && scope.findViewById(extras) instanceof ViewGroup icons) {
                    // Some headers expose only the extras row. The trailing square follows the friends pill.
                    for (int j = icons.getChildCount() - 1; j >= 0; j--) {
                        View child = icons.getChildAt(j);
                        if (STORY_TAG.equals(child.getTag()) || child.getVisibility() != View.VISIBLE) continue;
                        if (child.getHeight() > 0 && Math.abs(child.getWidth() - child.getHeight()) <= 2) {
                            menu = child;
                            break;
                        }
                    }
                }
                if (menu != null) {
                    // Never bind the first header in a pager to a neighbouring story.
                    for (View v = menu; v != null && v != scope; v = v.getParent() instanceof View p ? p : null) {
                        if (v.getId() == ResIds.id(root.getContext(), "view_pager")
                                || v.getClass().getName().contains("ViewPager")) return false;
                    }
                    return placeStoryButton(menu, binding);
                }
                if (binding.current != null || (group != 0 && scope.getId() == group)) break;
            }
            scope = scope.getParent() instanceof View parent ? parent : null;
        }
        return false;
    }

    private static boolean placeStoryButton(View menu, StoryBinding binding) {
        // The menu is one of the header's row of icons; some story cards wrap it once more.
        headerState = "unsupported menu parent";
        View at = menu;
        int levels = 0;
        while (!(at.getParent() instanceof LinearLayout l && l.getOrientation() == LinearLayout.HORIZONTAL)) {
            if (++levels > 4 || !(at.getParent() instanceof ViewGroup g) || g.getChildCount() > 6
                    || g.getId() == ResIds.id(menu.getContext(), "reel_viewer_header_container")) return false;
            at = g;
        }
        LinearLayout row = (LinearLayout) at.getParent();
        Context ctx = row.getContext();
        ImageView button = row.findViewWithTag(STORY_TAG);
        if (button == null) {
            int icon = ResIds.drawable(ctx, "instagram_download_pano_outline_24");
            if (icon == 0) icon = ResIds.drawable(ctx, "instagram_download_outline_24");
            if (icon == 0) icon = android.R.drawable.stat_sys_download;
            button = new ImageView(ctx);
            button.setTag(STORY_TAG);
            button.setImageResource(icon);
            button.setScaleType(ImageView.ScaleType.CENTER);
            button.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            button.setContentDescription(I18n.t(ctx, R.string.ig_dl_title));
            int size = Math.round(48 * ctx.getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, size);
            p.gravity = android.view.Gravity.CENTER_VERTICAL;
            row.addView(button, row.indexOfChild(at), p);
            ModuleLog.line(TAG + "story button added");
        }
        headerState = "inserted before menu";
        button.setVisibility(View.VISIBLE);
        button.setOnClickListener(v -> {
            if (on()) downloadStory(activityOf(v), binding.resolve());
        });
        return true;
    }

    /** The Activity behind a view; story views can carry a plain themed context. */
    static Context activityOf(View v) {
        Context c = v.getContext();
        for (int i = 0; i < 8 && c instanceof android.content.ContextWrapper w; i++) {
            if (c instanceof android.app.Activity) return c;
            if (w.getBaseContext() == c) break;
            c = w.getBaseContext();
        }
        android.app.Activity a = ps.reso.instaeclipse.mods.ui.UIHookManager.getLastResumedActivity();
        return a != null ? a : v.getContext();
    }

    private static void downloadStory(Context ctx, Object item) {
        if (item == null) {
            SelectedMediaDownloads.unavailable(ctx, null);
            return;
        }
        try {
            Object media = SelectedMediaAdapter.mediaOfReelItem(item);
            SelectedMediaDownloads.Captured captured = SelectedMediaDownloads.capture(ctx, media, "story");
            // The Activity's format picker can sit behind a modal story viewer.
            // Keep the picker in the overflow menu and save the primary asset here.
            SelectedMediaSnapshot story = captured.media;
            if (!captured.children.isEmpty()) {
                SelectedMediaDownloads.unavailable(ctx, null);
                return;
            }
            boolean photo = !story.video || (story.photoWithMusic && story.imageUrl != null);
            if (photo) {
                // An underlying rendition is preferred, but its pixels are not verified here.
                captured = captured.withOriginal(story.preferOriginalStoryPhoto());
                SelectedMediaAdapter.traceStory("header selected=" + (story.hasStoryBase ? "underlying"
                        : captured.original ? "display" : "largest") + " unique=" + story.imageUrls.size()
                        + " music=" + story.photoWithMusic + " distinct="
                        + (story.originalImageUrl != null && !story.originalImageUrl.equals(story.imageUrl)));
                ModuleLog.line(TAG + "story photo candidates=" + story.imageUrls.size()
                        + " underlying=" + story.hasStoryBase + " original=" + captured.original + " distinct="
                        + (captured.original && !story.originalImageUrl.equals(story.imageUrl)));
            }
            SelectedMediaDownloads.start(ctx, captured, !photo);
        } catch (Throwable unavailable) {
            SelectedMediaDownloads.unavailable(ctx, unavailable);
        }
    }
}
