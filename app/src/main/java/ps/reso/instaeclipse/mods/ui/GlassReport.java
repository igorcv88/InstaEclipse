package ps.reso.instaeclipse.mods.ui;

import android.os.Build;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/** The glass part of the health report: what is on and what it really drew in this session. */
public final class GlassReport {
    private static final String[] SWITCHES = {"glassTabBar", "floatingTabBar", "glassReelsBehind", "glassSheets", "glassChats",
            "glassChatBubbles", "glassReelsButtons", "glassTopBar", "glassExploreBar", "glassProfileBar", "glassStoryBar",
            "glassMenus", "glassCalls"};

    private GlassReport() {}

    public static String format() {
        List<String> on = new ArrayList<>();
        for (String s : SWITCHES) {
            try {
                Field f = FeatureFlags.class.getField(s);
                if (f.getBoolean(null)) on.add(s);
            } catch (ReflectiveOperationException ignored) {}
        }
        return "on: " + (on.isEmpty() ? "none" : String.join(", ", on)) + '\n'
                + "refraction: " + (Build.VERSION.SDK_INT < 33 ? "needs Android 13" : GlassLook.broken ? "off after an error" : "available") + '\n'
                + "panes drawn: " + GlassPane.drawn() + '\n'
                + "chat bubbles: " + GlassClassicBubbles.status() + '\n'
                + "bottom bar gap: " + GlassTabBarHook.bottomGap() + " px\n";
    }
}
