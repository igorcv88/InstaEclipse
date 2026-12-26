package ps.reso.instaeclipse.ui.cosmetics;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.wallpaper.ChatWallpapers;
import ps.reso.instaeclipse.ui.wallpaper.WallShaders;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperSpec;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * The downloaded cosmetics at work inside Instagram: which one each place uses (the pref
 * {@code cosmeticsInUse}, {place: id}), their compiled programs for the hooks, and the start-up
 * migration of choices that moved from the APK to the catalog. The drawing code asks here on the
 * UI thread and gets null until a program is compiled (off the UI thread); it then keeps its own
 * look for that frame.
 */
public final class Cosmetics {

    private static final String TAG = "(InstaEclipse | Cosmetics) ";

    /** Places a downloaded program can take over. */
    public static final String P_RING = "ring", P_RING_SMALL = "ring_small", P_CHAT = "chatscene",
            P_STORYBAR = "storybar", P_TYPING = "typingdots", P_LIKE = "like";
    static final String[] PLACES = {P_RING, P_CHAT, P_STORYBAR, P_TYPING, P_LIKE};

    private static final ExecutorService BG = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ie-cosmetics");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Cosmetics() {}

    // ---- what is in use ----

    private static JSONObject inUseJson() {
        try {
            String s = FeatureFlags.cosmeticsInUse;
            return s == null || s.isEmpty() ? new JSONObject() : new JSONObject(s);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** Catalog id used at {@code place}, or "". */
    public static String inUse(String place) {
        return inUseJson().optString(place, "");
    }

    /** True when a place has a downloaded look chosen (it may still be compiling or missing). */
    public static boolean on(String place) {
        return Build.VERSION.SDK_INT >= 33 && !inUse(place).isEmpty();
    }

    /**
     * {@link #on} and not known to be broken or missing: a place whose download failed goes back
     * to its own look instead of a stand-in.
     */
    public static boolean active(String place) {
        if (!on(place)) return false;
        return PARTS.get(place + "\n" + inUse(place)) != NONE;
    }

    private static void setInUse(Map<String, String> changes) {
        JSONObject o = inUseJson();
        try {
            for (Map.Entry<String, String> e : changes.entrySet()) {
                if (e.getValue() == null || e.getValue().isEmpty()) o.remove(e.getKey());
                else o.put(e.getKey(), e.getValue());
            }
        } catch (Exception ignored) {
        }
        FeatureFlags.cosmeticsInUse = o.length() == 0 ? "" : o.toString();
        PARTS.clear();
        SettingsManager.saveAllFlags();
    }

    /** The places an item covers: its kind, or every part a pack has. */
    public static List<String> placesOf(Context ctx, CosmeticCatalog.Item it) {
        List<String> out = new ArrayList<>();
        switch (it.kind) {
            case CosmeticCatalog.RING: out.add(P_RING); break;
            case CosmeticCatalog.CHAT: out.add(P_CHAT); break;
            case CosmeticCatalog.STORYBAR: out.add(P_STORYBAR); break;
            case CosmeticCatalog.TYPING: out.add(P_TYPING); break;
            case CosmeticCatalog.PACK: {
                Map<String, CosmeticStore.PackPart> parts = CosmeticStore.pack(ctx, it);
                if (parts != null) for (String p : PLACES) if (parts.containsKey(p)) out.add(p);
                break;
            }
            default:
                break;
        }
        return out;
    }

    /** True when the item is what a place (or the all-chats wallpaper of this mode) shows now. */
    public static boolean isUsed(Context ctx, CosmeticCatalog.Item it, boolean dark) {
        if (it.isWallpaper()) {
            WallpaperSpec s = ChatWallpapers.get(null, dark);
            return s.kind == WallpaperSpec.CATALOG && it.id.equals(s.key);
        }
        for (String p : placesOf(ctx, it)) if (it.id.equals(inUse(p))) return true;
        return false;
    }

    /** Puts a downloaded item to use: a wallpaper for all chats (this mode), else its places. */
    public static void use(Context ctx, CosmeticCatalog.Item it, boolean dark) {
        if (it.isWallpaper()) {
            WallpaperSpec s = new WallpaperSpec(WallpaperSpec.CATALOG, it.id);
            s.dim = Math.round(it.dim(dark) * 80f);
            ChatWallpapers.set(null, dark, s);
            return;
        }
        Map<String, String> m = new HashMap<>();
        for (String p : placesOf(ctx, it)) m.put(p, it.id);
        setInUse(m);
    }

    /** Stops using it: the places go back to the character's own look (wallpapers to Instagram's). */
    public static void stop(Context ctx, CosmeticCatalog.Item it, boolean dark) {
        if (it.isWallpaper()) {
            if (isUsed(ctx, it, dark)) ChatWallpapers.set(null, dark, null);
            return;
        }
        Map<String, String> m = new HashMap<>();
        for (String p : PLACES) if (it.id.equals(inUse(p))) m.put(p, "");
        setInUse(m);
    }

    /** Every id a choice points at (places and chat wallpapers), so nothing in use is pruned or forgotten. */
    public static Set<String> idsInUse() {
        Set<String> ids = new HashSet<>();
        JSONObject o = inUseJson();
        for (Iterator<String> k = o.keys(); k.hasNext(); ) {
            String v = o.optString(k.next(), "");
            if (!v.isEmpty()) ids.add(v);
        }
        ids.addAll(ChatWallpapers.catalogIds());
        ids.addAll(CharacterPacks.idsInUse());
        return ids;
    }

    /** The theme accent for {@code iAccent}. */
    public static int accent() {
        return FeatureFlags.themeAccentColor;
    }

    // ---- programs ----

    /**
     * Compiles one AGSL file of an installed item ({@code fileKey} in its files) with its textures.
     * Blocking: call it off the UI thread. Null when it is missing, fails the checks or doesn't compile.
     */
    @Nullable
    public static CosmeticShader.Program program(Context ctx, CosmeticCatalog.Item it, String fileKey, String kind) {
        File f = CosmeticStore.file(ctx, it, fileKey);
        if (f == null) return null;
        Map<String, Bitmap> tex = new HashMap<>();
        for (Map.Entry<String, String> e : it.textures().entrySet()) {
            File tf = CosmeticStore.fileForPath(ctx, it, e.getValue());
            Bitmap b = tf == null ? null : decodeTexture(tf);
            if (b == null) return null;
            tex.put(e.getKey(), b);
        }
        return compileFile(f, kind, tex);
    }

    @Nullable
    private static CosmeticShader.Program compileFile(File f, String kind, Map<String, Bitmap> tex) {
        if (Build.VERSION.SDK_INT < 33) return null;
        try {
            if (f.length() > CosmeticCatalog.SHADER_MAX) return null;
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            String src = new String(b, StandardCharsets.US_ASCII);
            return CosmeticShader.compile(sha(b), src, kind, tex);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "read " + f.getName() + ": " + t);
            return null;
        }
    }

    /** Ready programs by place; a missing entry starts a compile, NONE marks one that can't be made. */
    private static final ConcurrentHashMap<String, Object> PARTS = new ConcurrentHashMap<>();
    private static final Object NONE = new Object(), BUSY = new Object();

    /** The ring program for a place, or null (not chosen, compiling, missing or broken). */
    @Nullable
    public static CosmeticShader.Program ring(Context ctx, boolean small) {
        if (!on(P_RING)) return null;
        if (small) {
            CosmeticShader.Program p = part(ctx, P_RING_SMALL);
            if (p != null) return p;
        }
        return part(ctx, P_RING);
    }

    /** The program a place uses now, or null; compiles it in the background on first ask. */
    @Nullable
    public static CosmeticShader.Program part(Context ctx, String place) {
        String owner = place.equals(P_RING_SMALL) ? P_RING : place;
        if (ctx == null || !on(owner)) return null;
        String id = inUse(owner);
        String key = place + "\n" + id;
        Object o = PARTS.get(key);
        if (o instanceof CosmeticShader.Program p) return p;
        if (o != null) return null;
        PARTS.put(key, BUSY);
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BG.execute(() -> {
            CosmeticShader.Program p = null;
            try {
                p = make(app, id, place);
            } catch (Throwable t) {
                ModuleLog.error(TAG + place + " " + id + ": " + t);
            }
            // only if nobody cleared the cache meanwhile (a newer choice compiles on its own)
            PARTS.replace(key, BUSY, p != null ? p : NONE);
        });
        return null;
    }

    /**
     * A program of a hosted character's pack ({@link CharacterPacks}) for {@code place} (ring,
     * ring_small or chatscene), or null while it isn't downloaded, is compiling or is broken: the
     * place then shows its shared look. Compiles in the background on first ask; a download
     * clears the cache ({@link #changed()}).
     */
    @Nullable
    public static CosmeticShader.Program character(@Nullable Context ctx, int style, String place) {
        String id = CharacterPacks.id(style);
        if (ctx == null || id == null || Build.VERSION.SDK_INT < 33) return null;
        String key = "char\n" + place + "\n" + id;
        Object o = PARTS.get(key);
        if (o instanceof CosmeticShader.Program p) return p;
        if (o != null) return null;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        PARTS.put(key, BUSY);
        BG.execute(() -> {
            CosmeticShader.Program p = null;
            try {
                p = make(app, id, place);
            } catch (Throwable t) {
                ModuleLog.error(TAG + place + " " + id + ": " + t);
            }
            PARTS.replace(key, BUSY, p != null ? p : NONE);
        });
        return null;
    }

    /**
     * Fetches the packs and items the current choices need and aren't here (after the user picks
     * a character, or settings arrive from the companion app). Same network rules as at start-up.
     */
    public static void ensureChosen(@Nullable Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        BG.execute(() -> {
            try {
                fetchMissing(app, false);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "fetch: " + t);
            }
        });
    }

    @Nullable
    private static CosmeticShader.Program make(Context ctx, String id, String place) {
        CosmeticCatalog.Item it = CosmeticStore.installed(ctx, id);
        if (it == null) return null;
        if (CosmeticCatalog.PACK.equals(it.kind)) {
            Map<String, CosmeticStore.PackPart> parts = CosmeticStore.pack(ctx, it);
            CosmeticStore.PackPart pp = parts == null ? null : parts.get(place);
            if (pp == null) return null;
            Map<String, Bitmap> tex = new HashMap<>();
            for (Map.Entry<String, File> e : pp.textures.entrySet()) {
                Bitmap b = decodeTexture(e.getValue());
                if (b == null) return null;
                tex.put(e.getKey(), b);
            }
            return compileFile(pp.file, place, tex);
        }
        if (place.equals(P_RING_SMALL)) {
            String small = it.smallPath();
            if (small == null) return null;
            File f = CosmeticStore.fileForPath(ctx, it, small);
            return f == null ? null : compileFile(f, P_RING_SMALL, texturesOf(ctx, it));
        }
        return program(ctx, it, "main", it.kind);
    }

    /** Shader textures are drawn at ring/chat size: 1024 px a side is plenty and keeps memory low. */
    @Nullable
    private static Bitmap decodeTexture(File f) {
        return CosmeticCatalog.decodeSampled(f, Math.min(1024, CosmeticCatalog.TEXTURE_SIDE_MAX));
    }

    private static Map<String, Bitmap> texturesOf(Context ctx, CosmeticCatalog.Item it) {
        Map<String, Bitmap> tex = new HashMap<>();
        for (Map.Entry<String, String> e : it.textures().entrySet()) {
            File tf = CosmeticStore.fileForPath(ctx, it, e.getValue());
            Bitmap b = tf == null ? null : decodeTexture(tf);
            if (b != null) tex.put(e.getKey(), b);
        }
        return tex;
    }

    /**
     * Draws the downloaded program of a place (story bar, typing dots) into a rectangle, its
     * coordinates starting at the rectangle's top left. False when there is none ready, so the
     * caller draws its own look.
     */
    public static boolean drawPlace(android.graphics.Canvas c, String place, float l, float t, float r, float b,
                                    float timeSec, float progress) {
        if (Build.VERSION.SDK_INT < 33 || !c.isHardwareAccelerated() || !on(place)) return false;
        CosmeticShader.Program prog = part(SettingsManager.appContext(), place);
        if (prog == null || !(prog.shader instanceof android.graphics.RuntimeShader s)) return false;
        float w = r - l, h = b - t;
        if (w <= 0f || h <= 0f) return false;
        android.content.Context ctx = SettingsManager.appContext();
        CosmeticShader.bind(prog, w, h, timeSec, ctx != null && dark(ctx), accent(), 0f, 0f, progress);
        PAINT.setShader(s);
        int save = c.save();
        c.translate(l, t);
        c.drawRect(0f, 0f, w, h, PAINT);
        c.restoreToCount(save);
        PAINT.setShader(null);
        return true;
    }

    private static final android.graphics.Paint PAINT = new android.graphics.Paint();

    /** Forget compiled place programs (after a download, update or removal). */
    public static void changed() {
        PARTS.clear();
    }

    public static boolean dark(Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static String sha(byte[] b) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(b);
        StringBuilder sb = new StringBuilder(64);
        for (byte x : d) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    // ---- start-up: moved choices and missing downloads ----

    private static final AtomicBoolean STARTED = new AtomicBoolean();

    /**
     * Once per Instagram start, a little after it: rewrites chat wallpaper choices of live
     * wallpapers that moved to the catalog, then fetches any chosen item that isn't downloaded
     * (silently on an unmetered network, after asking once on a metered one). The built-in look
     * shows meanwhile and no choice is ever cleared.
     */
    public static void start(Context ctx) {
        if (ctx == null || !STARTED.compareAndSet(false, true)) return;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        MAIN.postDelayed(() -> BG.execute(() -> {
            try {
                if (migrate()) ModuleLog.line(TAG + "moved live wallpaper choices to the catalog");
                Set<String> ids = idsInUse();
                if (!ids.isEmpty()) ModuleLog.line(TAG + "in use: " + ids);
                fetchMissing(app, false);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "start: " + t);
            }
        }), 8000);
    }

    /** Rewrites moved live wallpapers (saved as LIVE + old key) to CATALOG + id. True when something changed. */
    static boolean migrate() {
        boolean[] changed = {false};
        FeatureFlags.chatWallpaper = migrateJson(FeatureFlags.chatWallpaper, changed);
        FeatureFlags.chatWallpaperLight = migrateJson(FeatureFlags.chatWallpaperLight, changed);
        String chats = FeatureFlags.chatWallpaperChats;
        if (chats != null && !chats.isEmpty()) {
            try {
                JSONObject all = new JSONObject(chats);
                for (Iterator<String> k = all.keys(); k.hasNext(); ) {
                    JSONObject o = all.optJSONObject(k.next());
                    if (o == null) continue;
                    for (String slot : new String[]{"d", "l"}) {
                        if (o.has(slot)) o.put(slot, migrateJson(o.optString(slot, ""), changed));
                    }
                }
                if (changed[0]) FeatureFlags.chatWallpaperChats = all.toString();
            } catch (Exception ignored) {
            }
        }
        if (changed[0]) SettingsManager.saveAllFlags();
        return changed[0];
    }

    static String migrateJson(String json, boolean[] changed) {
        WallpaperSpec s = WallpaperSpec.fromJson(json);
        if (s.kind != WallpaperSpec.LIVE) return json;
        String id = WallShaders.movedId(s.key);
        if (id == null) return json;
        s.kind = WallpaperSpec.CATALOG;
        s.key = id;
        changed[0] = true;
        return s.toJson();
    }

    private static final AtomicBoolean ASKED = new AtomicBoolean();

    /** Downloads chosen items that aren't here. {@code allowed}: the user said yes on a metered network. */
    static void fetchMissing(Context ctx, boolean allowed) {
        Set<String> want = new HashSet<>();
        for (String id : idsInUse()) if (!CosmeticStore.isInstalled(ctx, id)) want.add(id);
        if (want.isEmpty() || !CosmeticCatalog.available()) return;
        if (!allowed && metered(ctx)) {
            if (ASKED.compareAndSet(false, true)) askLater(ctx, want, 0);
            return;
        }
        CosmeticCatalog.Catalog c = CosmeticCatalog.load(ctx, false);
        // a catalog cached before these items were published (it is kept a day): ask for a fresh one
        if (c == null || !hasAll(c, want)) c = CosmeticCatalog.load(ctx, true);
        if (c == null) return;
        if (!hasAll(c, want)) ModuleLog.line(TAG + "not in the catalog yet: " + want);
        boolean any = false;
        for (CosmeticCatalog.Item it : c.items) {
            if (!want.contains(it.id)) continue;
            try {
                CosmeticStore.download(ctx, it, null, new AtomicBoolean());
                ModuleLog.line(TAG + "downloaded the chosen " + it.id);
                any = true;
            } catch (Throwable t) {
                ModuleLog.error(TAG + "couldn't download the chosen " + it.id + ": " + t);
            }
        }
        if (any) {
            changed();
            MAIN.post(ps.reso.instaeclipse.mods.extras.ChatBackdropHook::refresh);
        }
    }

    private static boolean hasAll(CosmeticCatalog.Catalog c, Set<String> ids) {
        Set<String> left = new HashSet<>(ids);
        for (CosmeticCatalog.Item it : c.items) left.remove(it.id);
        return left.isEmpty();
    }

    @android.annotation.SuppressLint("MissingPermission") // runs inside Instagram, which holds ACCESS_NETWORK_STATE; elsewhere it counts as metered
    private static boolean metered(Context ctx) {
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            return cm == null || cm.isActiveNetworkMetered();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Asks once, on a focused Instagram screen, whether to download now on mobile data. */
    private static void askLater(Context ctx, Set<String> ids, int tries) {
        MAIN.postDelayed(() -> {
            Activity a = ps.reso.instaeclipse.mods.ui.UIHookManager.getLastResumedActivity();
            if (a == null || !a.hasWindowFocus()) {
                if (tries < 20) askLater(ctx, ids, tries + 1);
                return;
            }
            try {
                ps.reso.instaeclipse.utils.dialog.IeDialog d = new ps.reso.instaeclipse.utils.dialog.IeDialog(a)
                        .title(I18n.t(a, R.string.cos_get_ask_title))
                        .message(I18n.t(a, R.string.cos_get_ask_body));
                d.secondary(I18n.t(a, R.string.cos_get_later), null);
                d.primary(I18n.t(a, R.string.cos_get_download), () -> BG.execute(() -> fetchMissing(ctx, true)));
                d.show();
            } catch (Throwable t) {
                ModuleLog.error(TAG + "ask: " + t);
            }
        }, tries == 0 ? 2000 : 3000);
    }
}
