package ps.reso.instaeclipse.mods.media;

import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ps.reso.instaeclipse.utils.ui.ResIds;

/**
 * The story Instagram shows while the viewer opens or closes.
 *
 * <p>For those frames it isn't the viewer's own page: {@code ReelViewerAnimator} puts another copy of
 * the page next to the viewer, directly in the activity's content, and removes it when the animation
 * ends. A look that is only given to {@code reel_viewer_root} therefore arrives after the animation.</p>
 */
public final class StoryOpening {
    private StoryOpening() {}

    /** The group with the animated page, or null while no story opens or closes. */
    public static ViewGroup group(View decor) {
        if (decor == null || !(decor.findViewById(android.R.id.content) instanceof ViewGroup content)) return null;
        // Instagram keeps the animator in a tag of the content, and the animator keeps its group.
        int tag = ResIds.id(decor.getContext(), "reel_viewer_animator");
        Object animator = tag == 0 ? null : content.getTag(tag);
        if (animator != null) {
            for (Field field : groupFields(animator.getClass())) {
                try {
                    if (field.get(animator) instanceof ViewGroup group && group.getParent() == content)
                        return group.getVisibility() == View.VISIBLE ? group : null;
                } catch (IllegalAccessException ignored) {}
            }
        }
        int picture = ResIds.id(decor.getContext(), "animated_profile_picture");
        if (picture == 0) return null;
        for (int i = content.getChildCount() - 1; i >= 0; i--) {
            if (content.getChildAt(i) instanceof ViewGroup group && group.getVisibility() == View.VISIBLE
                    && hasChild(group, picture)) return group;
        }
        return null;
    }

    private static Class<?> animatorClass;
    private static List<Field> groups = Collections.emptyList();

    private static List<Field> groupFields(Class<?> animator) {
        if (animator == animatorClass) return groups;
        List<Field> found = new ArrayList<>();
        for (Field field : animator.getDeclaredFields()) {
            if (field.getType() != ViewGroup.class || Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            found.add(field);
        }
        animatorClass = animator;
        return groups = found;
    }

    /** The story pages in it. */
    public static List<View> pages(View decor) {
        ViewGroup group = group(decor);
        if (group == null) return Collections.emptyList();
        int media = ResIds.id(decor.getContext(), "reel_viewer_media_layout");
        List<View> pages = new ArrayList<>(1);
        for (int i = 0; media != 0 && i < group.getChildCount(); i++) {
            View page = group.getChildAt(i);
            if (page instanceof ViewGroup && page.findViewById(media) != null) pages.add(page);
        }
        return pages;
    }

    private static boolean hasChild(ViewGroup group, int id) {
        for (int i = 0; i < group.getChildCount(); i++) if (group.getChildAt(i).getId() == id) return true;
        return false;
    }
}
