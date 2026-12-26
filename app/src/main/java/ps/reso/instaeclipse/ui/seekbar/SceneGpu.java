package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.RuntimeShader;
import android.os.Build;

import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Compiles the character ring and chat programs from {@link SceneShaders}. A program that fails
 * to compile is remembered and the place falls back to the shared look.
 */
public final class SceneGpu {

    private static final String TAG = "(InstaEclipse | Scenes): ";
    private static final android.util.SparseArray<Object> RINGS = new android.util.SparseArray<>();
    private static final Set<String> FAILED = java.util.Collections.synchronizedSet(new HashSet<>());

    private SceneGpu() {}

    /** Whether a style has its own ring on this phone (the user's own picture keeps the shared one). */
    public static boolean hasRing(int style) {
        return Build.VERSION.SDK_INT >= 33 && style > 0 && style != CustomCharacter.STYLE
                && !FAILED.contains("r" + style) && SceneShaders.ring(style) != null;
    }

    public static boolean hasChat(int style) {
        return Build.VERSION.SDK_INT >= 33 && style > 0 && style != CustomCharacter.STYLE
                && !FAILED.contains("c" + style) && SceneShaders.chat(style) != null;
    }

    /**
     * The ring program for a style, shared by every ring of that style: setting a uniform makes a
     * new native shader, so draws already recorded keep their own values.
     */
    @Nullable
    static RuntimeShader ring(int style) {
        if (!hasRing(style)) return null;
        return cached(RINGS, style, "r" + style, () -> SceneShaders.ring(style));
    }

    /**
     * The program for {@code style} from {@code cache}, compiled on first use. The compile runs
     * outside any lock: a background warm-up of other designs never holds up the UI thread.
     */
    @android.annotation.SuppressLint("NewApi") // callers check Android 13 first
    @Nullable
    private static RuntimeShader cached(android.util.SparseArray<Object> cache, int style, String key,
                                        java.util.function.Supplier<String> src) {
        synchronized (cache) {
            Object s = cache.get(style);
            if (s != null) return (RuntimeShader) s;
        }
        String code = src.get();
        RuntimeShader made = code == null ? null : make(key, code);
        synchronized (cache) {
            Object s = cache.get(style);
            if (s != null) return (RuntimeShader) s;     // another thread finished first: share its program
            if (made != null) cache.put(style, made);
        }
        return made;
    }

    private static final android.util.SparseArray<Object> SMALL = new android.util.SparseArray<>();

    /**
     * The simplified ring for small avatars (feed, under about 48 dp): one bold hero and a plain
     * band, so it still reads at that size. Null when the style has none or it failed; the caller
     * then uses the full ring.
     */
    @Nullable
    static RuntimeShader ringSmall(int style) {
        if (!hasRing(style) || FAILED.contains("s" + style)) return null;
        return cached(SMALL, style, "s" + style, () -> SceneShaders.ringSmall(style));
    }

    private static final android.util.SparseArray<Object> CHATS = new android.util.SparseArray<>();

    /**
     * The chat program for a style, compiled once and shared (like the rings: a uniform change
     * makes a new native shader, so each scene keeps its own values), or null.
     */
    @Nullable
    public static RuntimeShader chat(int style) {
        if (!hasChat(style)) return null;
        return cached(CHATS, style, "c" + style, () -> SceneShaders.chat(style));
    }

    private static java.util.concurrent.ExecutorService compiler;

    /**
     * Compiles a chat program on its own background thread (not the stills' thread: a still
     * waiting for this compile would otherwise wait for itself), then runs {@code done} there.
     */
    public static synchronized void compileChat(int style, Runnable done) {
        if (compiler == null) compiler = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "IE-scene-compile");
            t.setPriority(Thread.NORM_PRIORITY - 1);
            t.setDaemon(true);
            return t;
        });
        compiler.execute(() -> {
            try {
                chat(style);
            } catch (Throwable ignored) {
            }
            done.run();
        });
    }

    /** The chat program if it is already compiled, else null (never compiles on the caller's thread). */
    @android.annotation.SuppressLint("NewApi") // the cache only fills on Android 13+
    @Nullable
    public static RuntimeShader chatIfReady(int style) {
        synchronized (CHATS) {
            return (RuntimeShader) CHATS.get(style);
        }
    }

    /**
     * Compiles the programs a design needs on a background thread, so the first story tray or
     * chat doesn't wait for the compiler on the UI thread.
     */
    public static void prewarm(int... styles) {
        if (Build.VERSION.SDK_INT < 33) return;
        Thread t = new Thread(() -> {
            for (int st : styles) {
                if (st <= 0) continue;
                try {
                    if (ps.reso.instaeclipse.ui.cosmetics.CharacterPacks.hosted(st)) {
                        // a downloaded pack: these start its compile (nothing yet while it isn't here)
                        android.content.Context ctx = ps.reso.instaeclipse.ui.cosmetics.CharacterPacks.context();
                        ps.reso.instaeclipse.ui.cosmetics.CharacterPacks.ring(ctx, st, true);
                        ps.reso.instaeclipse.ui.cosmetics.CharacterPacks.chat(ctx, st);
                        continue;
                    }
                    ring(st);
                    ringSmall(st);
                    chat(st);
                } catch (Throwable ignored) {
                }
            }
        }, "ie-scene-prewarm");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    @Nullable
    private static RuntimeShader make(String key, String src) {
        if (Build.VERSION.SDK_INT < 33) return null;
        try {
            return new RuntimeShader(src);
        } catch (Throwable t) {
            FAILED.add(key);
            ModuleLog.error(TAG + "⚠️ " + key + " did not compile, using the shared look: " + t.getMessage());
            return null;
        }
    }
}
