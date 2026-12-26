package ps.reso.instaeclipse.mods.ui;

import android.os.Build;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/** The glass part of the health report: what is on and what it really drew in this session. */
public final class GlassReport {
    private static final String[] SWITCHES = {"glassTabBar", "floatingTabBar", "glassReelsBehind", "glassSheets", "glassChats",
            "glassChatBubbles", "glassTopBar", "glassExploreBar", "glassProfileBar", "glassStoryBar",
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
                + "Feed video: " + GlassTabBarHook.feedVideoStatus() + "; last top: " + GlassTopBarHook.lastTopSource
                + "; last nav: " + GlassTabBarHook.lastNavSource + "; last popup: " + GlassMenuHook.lastBlur + '\n'
                + "Reel comments: " + GlassSheetHook.commentStatus + '\n'
                + materials()
                + "refraction: " + (Build.VERSION.SDK_INT < 33 ? "needs Android 13" : GlassLook.broken ? "off after an error" : "available") + '\n'
                + "panes drawn: " + GlassPane.drawn() + '\n'
                + "chat bubbles: " + GlassClassicBubbles.status() + '\n'
                + "profile buttons: " + GlassPageButtons.status() + '\n'
                + "top bars: " + GlassPinnedBar.status() + "; " + GlassTopBarHook.clock() + '\n'
                + "bottom bar gap: " + GlassTabBarHook.bottomGap() + " px\n";
    }

    /** The material of each surface, as the report of a phone where it looks wrong must show it. */
    private static String materials() {
        StringBuilder out = new StringBuilder();
        for (GlassConfig.Surface at : GlassConfig.Surface.values()) {
            GlassConfig.Params p = GlassConfig.resolve(at);
            out.append(at.id).append(": ").append(p.style.id).append(" blur ").append(p.blur).append(" refraction ").append(p.refraction)
                    .append('/').append(p.edgeStrength).append(" dispersion ").append(p.chromaticAberration)
                    .append(" tint ").append(p.tint).append(' ').append(p.tintMode.id).append('\n');
        }
        return out.toString();
    }
}

