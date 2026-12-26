package ps.reso.instaeclipse.ui.cosmetics;

import android.content.Context;

import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

import ps.reso.instaeclipse.ui.wallpaper.ChatWallpapers;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/**
 * Characters whose ring, small ring and chat scene are hosted as catalog packs instead of being
 * built in (2026-12-23, to keep the APK small). The character itself stays: its name, seek bar,
 * like, story bar, typing dots, pull to refresh and the Canvas looks below Android 13 are all
 * still in the app. Only the three GPU programs come from the pack, downloaded on first use; until
 * then the place shows the shared ring and the plain chat sky.
 *
 * <p>The table must match tools/cosmetics-repo/tools/convert_characters.py. Ids are fixed forever.
 */
public final class CharacterPacks {

    private CharacterPacks() {}

    private static final int[] STYLES = {3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 18, 19, 28, 29,
            38, 39, 40, 41, 42, 43, 44, 45};
    private static final String[] IDS = {"CharAnime", "CharSnail", "CharCute", "CharGlass", "CharArcade",
            "CharRocket", "CharAurora", "CharHeartbeat", "CharComet", "CharThread", "CharWeb", "CharOoze",
            "CharKatana", "CharStretch", "CharCharge", "CharNinja", "CharSeaFriend",
            "VibeMicDrop", "VibeStormKeys", "VibeOrbit", "VibePaperPlane", "VibeLowrider", "VibeCairoRock",
            "VibeBlackRose", "VibePhoenix"};

    @Nullable
    private static Context attached;

    /** The companion app's screens (Characters studio) have no Instagram context: they give theirs here. */
    public static void attach(@Nullable Context ctx) {
        if (ctx != null) attached = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
    }

    /** Instagram's context inside Instagram, else the one {@link #attach} got, or null. */
    @Nullable
    public static Context context() {
        Context c = ps.reso.instaeclipse.utils.core.SettingsManager.appContext();
        return c != null ? c : attached;
    }

    /** The pack id of a design, or null when its ring and chat are built in. */
    @Nullable
    public static String id(int style) {
        for (int i = 0; i < STYLES.length; i++) if (STYLES[i] == style) return IDS[i];
        return null;
    }

    /** The design a pack id belongs to, or 0. */
    public static int style(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return STYLES[i];
        return 0;
    }

    public static boolean hosted(int style) {
        return id(style) != null;
    }

    /** True when the design's pack is downloaded here (or the design needs none). */
    public static boolean ready(@Nullable Context ctx, int style) {
        String id = id(style);
        return id == null || (ctx != null && CosmeticStore.isInstalled(ctx, id));
    }

    /**
     * Whether the Characters studio gives a design its own card in a place that needs its pack:
     * when the pack is here (or downloading) or the design is in use. The others wait behind Get more.
     */
    public static boolean listed(boolean readyOrFetching, boolean inUse) {
        return readyOrFetching || inUse;
    }

    /** Designs the ring and chat places (and Character chat wallpapers) use now. */
    public static Set<Integer> stylesInUse() {
        Set<Integer> s = new HashSet<>();
        s.add(FeatureFlags.seekBarDesign(FeatureFlags.seekBarRing));
        s.add(FeatureFlags.seekBarDesign(FeatureFlags.seekBarChat));
        for (String key : ChatWallpapers.characterKeys()) {
            s.add(ps.reso.instaeclipse.ui.wallpaper.WallpaperView.characterStyle(key));
        }
        s.remove(0);
        return s;
    }

    /** Pack ids of the designs in use. */
    public static Set<String> idsInUse() {
        Set<String> ids = new HashSet<>();
        for (int st : stylesInUse()) {
            String id = id(st);
            if (id != null) ids.add(id);
        }
        return ids;
    }

    /** The catalog entry of a design's pack, or null (offline with no cached catalog). Blocking. */
    @Nullable
    public static CosmeticCatalog.Item item(Context ctx, int style) {
        String id = id(style);
        if (id == null || !CosmeticCatalog.available()) return null;
        for (boolean fresh : new boolean[]{false, true}) {   // a day-old cached catalog may not have it yet
            CosmeticCatalog.Catalog c = CosmeticCatalog.load(ctx, fresh);
            if (c == null) continue;
            for (CosmeticCatalog.Item it : c.items) if (id.equals(it.id)) return it;
        }
        return null;
    }

    /** The catalog preview of a design's pack (cached a day), or null. Blocking. */
    @Nullable
    public static android.graphics.Bitmap preview(Context ctx, int style) {
        CosmeticCatalog.Item it = item(ctx, style);
        return it == null ? null : CosmeticCatalog.preview(ctx, it);
    }

    /** Downloads a design's pack if it isn't here. True when it is here afterwards. Blocking. */
    public static boolean download(Context ctx, int style) throws Exception {
        if (ready(ctx, style)) return true;
        CosmeticCatalog.Item it = item(ctx, style);
        if (it == null) return false;
        CosmeticStore.download(ctx, it, null, new java.util.concurrent.atomic.AtomicBoolean());
        Cosmetics.changed();
        return ready(ctx, style);
    }

    /** The ring program of a hosted design (the small-avatar one when {@code small} and it has one), or null. */
    @Nullable
    public static CosmeticShader.Program ring(@Nullable Context ctx, int style, boolean small) {
        if (small) {
            CosmeticShader.Program p = Cosmetics.character(ctx, style, Cosmetics.P_RING_SMALL);
            if (p != null) return p;
        }
        return Cosmetics.character(ctx, style, Cosmetics.P_RING);
    }

    @Nullable
    public static CosmeticShader.Program chat(@Nullable Context ctx, int style) {
        return Cosmetics.character(ctx, style, Cosmetics.P_CHAT);
    }
}
