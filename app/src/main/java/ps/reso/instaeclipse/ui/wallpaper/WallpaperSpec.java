package ps.reso.instaeclipse.ui.wallpaper;

import androidx.annotation.NonNull;

import org.json.JSONObject;

/**
 * One chat wallpaper choice and its options, saved as a small JSON string in the prefs
 * ({@code chatWallpaper}, {@code chatWallpaperLight} and the per-chat map).
 */
public final class WallpaperSpec {
    public static final int NONE = 0;       // Instagram's own chat background (saved as NONE_JSON when picked)
    public static final int LIVE = 1;       // procedural shader, key = WallShaders.KEYS[i]
    public static final int MOVING = 2;     // layered parallax scene, key = MovingScenes.KEYS[i]
    public static final int LIBRARY = 3;    // hosted image, key = catalog id (file kept by WallpaperStore)
    public static final int OWN = 4;        // the user's photo / GIF / video, key = file name in WallpaperStore
    public static final int CHARACTER = 5;  // the Characters living background, key = design number or "" for the synced one
    public static final int CATALOG = 6;    // a downloaded cosmetic (wallpaper.static / moving / live), key = catalog id

    /**
     * Saved text for a picked "Instagram's own". An empty pref means nothing was picked, so the
     * Characters scene shows (when a character is on); this one keeps Instagram's background.
     */
    public static final String NONE_JSON = "{\"k\":0}";

    public static final int MOTION_STILL = 0, MOTION_TILT = 1, MOTION_PAN = 2;
    /** For CHARACTER the motion means: live scene (the old default), live with tilt, one still frame. */
    public static final int CHAR_LIVE = 0, CHAR_TILT = 1, CHAR_STILL = 2;

    public int kind = NONE;
    @NonNull public String key = "";
    public int dim = 0;          // 0..80, % black (dark mode) or white (light mode) over the picture
    public int blur = 0;         // 0..100
    public int motion = MOTION_STILL;   // for LIBRARY / OWN images; MOVING scenes always tilt (when tilt is on)
    public boolean scrim = true; // keep bubbles readable: automatic scrim from the picture's brightness
    public float focusX = 0.5f, focusY = 0.5f, zoom = 1f;   // crop / position for images and videos

    public WallpaperSpec() {}

    public WallpaperSpec(int kind, @NonNull String key) {
        this.kind = kind;
        this.key = key;
    }

    public boolean isNone() { return kind == NONE; }

    public WallpaperSpec copy() {
        WallpaperSpec s = new WallpaperSpec(kind, key);
        s.dim = dim;
        s.blur = blur;
        s.motion = motion;
        s.scrim = scrim;
        s.focusX = focusX;
        s.focusY = focusY;
        s.zoom = zoom;
        return s;
    }

    @NonNull
    public String toJson() {
        if (kind == NONE) return "";
        try {
            JSONObject o = new JSONObject();
            o.put("k", kind).put("id", key).put("dim", dim).put("blur", blur).put("mo", motion)
                    .put("scrim", scrim).put("fx", focusX).put("fy", focusY).put("z", zoom);
            return o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Parses a saved choice; empty, broken or unknown text gives NONE. */
    @NonNull
    public static WallpaperSpec fromJson(String json) {
        WallpaperSpec s = new WallpaperSpec();
        if (json == null || json.isEmpty()) return s;
        try {
            JSONObject o = new JSONObject(json);
            int k = o.optInt("k", NONE);
            if (k < NONE || k > CATALOG) return s;
            s.kind = k;
            s.key = o.optString("id", "");
            s.dim = clamp(o.optInt("dim", 0), 0, 80);
            s.blur = clamp(o.optInt("blur", 0), 0, 100);
            s.motion = clamp(o.optInt("mo", MOTION_STILL), 0, 2);
            s.scrim = o.optBoolean("scrim", true);
            s.focusX = clampF((float) o.optDouble("fx", 0.5), 0f, 1f);
            s.focusY = clampF((float) o.optDouble("fy", 0.5), 0f, 1f);
            s.zoom = clampF((float) o.optDouble("z", 1.0), 1f, 4f);
        } catch (Exception e) {
            return new WallpaperSpec();
        }
        return s;
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private static float clampF(float v, float lo, float hi) {
        if (Float.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
