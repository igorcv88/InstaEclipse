package ps.reso.instaeclipse.ui.cosmetics;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Downloaded AGSL programs (the shader contract in docs/COSMETICS-CATALOG.md). {@link #check}
 * runs the static checks of docs/COSMETICS-APP.md before anything is compiled; {@link #compile}
 * builds the RuntimeShader once (off the UI thread is fine) and caches it by the text's sha256.
 * A failed compile is remembered for the rest of the process and the caller falls back to the
 * built-in default.
 */
public final class CosmeticShader {
    private static final String TAG = CosmeticCatalog.TAG;

    public static final String RING_SMALL = "ring_small";
    public static final String LIKE = "like";

    /** Bits of {@link Program#mask}: which contract uniforms the program declares. */
    public static final int U_RES = 1, U_TIME = 2, U_DARK = 4, U_ACCENT = 8, U_INNER = 16, U_OUTER = 32, U_PROGRESS = 64;

    public static final class Program {
        /** A RuntimeShader on API 33+. */
        public final Object shader;
        public final int mask;
        public final String[] textureNames;
        /** The bound textures (android.graphics.BitmapShader), same order as the names. */
        final Object[] textures;
        float texW = -1f, texH = -1f;

        Program(Object shader, int mask, String[] textureNames) {
            this(shader, mask, textureNames, new Object[0]);
        }

        Program(Object shader, int mask, String[] textureNames, Object[] textures) {
            this.shader = shader;
            this.mask = mask;
            this.textureNames = textureNames;
            this.textures = textures;
        }
    }

    private static final Map<String, Program> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> FAILED = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static final Pattern MAIN = Pattern.compile("\\bhalf4\\s+main\\s*\\(\\s*float2\\s+[A-Za-z_][A-Za-z0-9_]*\\s*\\)");
    private static final Pattern UNIFORM_DECL = Pattern.compile("uniform\\s+([A-Za-z0-9_]+)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*;");
    private static final Pattern FOR_HEAD = Pattern.compile(
            "for\\s*\\(\\s*(?:int|float)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*-?([0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)\\s*;"
                    + "\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*(<=|<)\\s*([0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)\\s*;");
    private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Set<String> GLOBAL_QUALIFIERS = new HashSet<>(java.util.Arrays.asList(
            "in", "out", "inout", "varying", "attribute", "buffer"));

    private CosmeticShader() {}

    static boolean isRing(String kind) {
        return CosmeticCatalog.RING.equals(kind) || RING_SMALL.equals(kind);
    }

    static boolean knownKind(String kind) {
        return isRing(kind) || LIKE.equals(kind) || CosmeticCatalog.STORYBAR.equals(kind)
                || CosmeticCatalog.TYPING.equals(kind) || CosmeticCatalog.CHAT.equals(kind)
                || CosmeticCatalog.WALL_LIVE.equals(kind);
    }

    /**
     * The static checks: null when {@code src} may be compiled as {@code kind} (a catalog shader
     * kind or a pack part: ring, ring_small, like, storybar, typingdots, chatscene,
     * wallpaper.live), else a short reason. {@code textureNames} are the iImageN params name.
     */
    @Nullable
    public static String check(@Nullable String src, String kind, @Nullable Set<String> textureNames) {
        if (src == null || src.isEmpty()) return "empty";
        if (!knownKind(kind)) return "not a shader kind";
        if (src.length() > CosmeticCatalog.SHADER_MAX
                || src.getBytes(StandardCharsets.UTF_8).length > CosmeticCatalog.SHADER_MAX) return "larger than 64 KB";
        String s = stripComments(src);
        if (s == null) return "unclosed comment";
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch > 0x7e || (ch < 0x20 && ch != '\n' && ch != '\r' && ch != '\t')) return "not plain ASCII";
        }
        if (s.indexOf('#') >= 0) return "# directives are not allowed";
        if (!MAIN.matcher(s).find()) return "no half4 main(float2 p)";

        Set<String> names = textureNames == null ? Collections.emptySet() : textureNames;
        Set<String> seen = new HashSet<>();
        int depth = 0, paren = 0;
        Matcher word = WORD.matcher(s);
        int i = 0;
        while (i < s.length()) {
            char ch = s.charAt(i);
            if (ch == '{') { depth++; i++; continue; }
            if (ch == '}') { depth--; i++; continue; }
            if (ch == '(') { paren++; i++; continue; }
            if (ch == ')') { paren--; i++; continue; }
            if (!(Character.isLetter(ch) || ch == '_') || (i > 0 && isIdent(s.charAt(i - 1)))) { i++; continue; }
            if (!word.find(i) || word.start() != i) { i++; continue; }
            String w = word.group();
            switch (w) {
                case "while": return "while loops are not allowed";
                case "do": return "do loops are not allowed";
                case "layout": return "layout is not allowed";
                case "for": {
                    Matcher m = FOR_HEAD.matcher(s);
                    if (!at(m, i, s) || !m.group(1).equals(m.group(3))) return "for loop without a constant bound";
                    double bound;
                    try {
                        bound = Double.parseDouble(m.group(5));
                    } catch (NumberFormatException e) {
                        return "for loop without a constant bound";
                    }
                    if (bound > 64) return "for loop bound above 64";
                    break;
                }
                case "uniform": {
                    if (depth != 0 || paren != 0) return "uniform inside a function";
                    Matcher m = UNIFORM_DECL.matcher(s);
                    if (!at(m, i, s)) return "unreadable uniform";
                    String why = uniformOk(m.group(1), m.group(2), kind, names);
                    if (why != null) return why;
                    if (!seen.add(m.group(2))) return "uniform " + m.group(2) + " twice";
                    i = m.end();
                    continue;
                }
                default:
                    if (depth == 0 && paren == 0 && GLOBAL_QUALIFIERS.contains(w)) return w + " globals are not allowed";
            }
            i = word.end();
        }
        if (depth != 0 || paren != 0) return "unbalanced brackets";
        return null;
    }

    /** Matches m right at index i. Android's ICU regex anchors \G at 0 after find(i), so no \G here. */
    private static boolean at(Matcher m, int i, String s) {
        m.region(i, s.length());
        return m.lookingAt();
    }

    private static boolean isIdent(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    @Nullable
    private static String uniformOk(String type, String name, String kind, Set<String> textureNames) {
        boolean ok;
        switch (name) {
            case "iResolution": ok = "float2".equals(type); break;
            case "iTime":
            case "iDark": ok = "float".equals(type); break;
            case "iAccent": ok = "float4".equals(type) || "half4".equals(type); break;
            case "iInner":
            case "iOuter":
                if (!isRing(kind)) return name + " is for rings only";
                ok = "float".equals(type);
                break;
            case "iProgress":
                if (!isRing(kind) && !LIKE.equals(kind) && !CosmeticCatalog.STORYBAR.equals(kind)) return name + " is not for " + kind;
                ok = "float".equals(type);
                break;
            default:
                if (CosmeticCatalog.IMAGE_NAME.matcher(name).matches()) {
                    if (!textureNames.contains(name)) return name + " is not named in uniforms";
                    ok = "shader".equals(type);
                } else {
                    return "unknown uniform " + name;
                }
        }
        return ok ? null : "wrong type for " + name;
    }

    /** {@code src} without // and block comments (a comment becomes a space); null when one isn't closed. */
    @Nullable
    static String stripComments(String src) {
        StringBuilder sb = new StringBuilder(src.length());
        int i = 0, n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                int e = src.indexOf('\n', i);
                if (e < 0) break;
                sb.append(' ');
                i = e;
            } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                int e = src.indexOf("*/", i + 2);
                if (e < 0) return null;
                sb.append(' ');
                i = e + 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------ compile

    /** True when {@code key} failed to compile in this process. */
    public static boolean failed(String key) { return FAILED.contains(key); }

    /**
     * The compiled program for {@code src} (cached by {@code key}, the text's sha256), with
     * {@code textures} bound to their iImageN. Null below Android 13, when the checks refuse it or
     * when it doesn't compile (remembered: never retried in this process).
     */
    @Nullable
    public static Program compile(String key, String src, String kind, @Nullable Map<String, Bitmap> textures) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || key == null) return null;
        Program p = CACHE.get(key);
        if (p != null) return p;
        if (FAILED.contains(key)) return null;
        Set<String> names = textures == null ? Collections.emptySet() : textures.keySet();
        String why = check(src, kind, names);
        if (why != null) {
            FAILED.add(key);
            ModuleLog.line(TAG + "shader " + key + " refused: " + why);
            return null;
        }
        try {
            p = Gpu.make(src, textures);
        } catch (Throwable t) {
            FAILED.add(key);
            ModuleLog.error(TAG + "shader " + key + " failed: " + t);
            return null;
        }
        Program old = CACHE.putIfAbsent(key, p);
        return old != null ? old : p;
    }

    /**
     * Sets the contract uniforms the program declares. {@code accentArgb} goes in premultiplied,
     * time wraps every 3600 s. Call on the thread that draws.
     */
    public static void bind(@Nullable Program p, float w, float h, float timeSec, boolean dark, int accentArgb,
                            float inner, float outer, float progress) {
        if (p == null || p.shader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        Gpu.bind(p, w, h, timeSec, dark, accentArgb, inner, outer, progress);
    }

    /** Tests only. */
    static void clearForTest() {
        CACHE.clear();
        FAILED.clear();
    }

    private static final Map<Object, float[]> TEX_SIZES = Collections.synchronizedMap(new java.util.WeakHashMap<>());

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Gpu {
        static Program make(String src, @Nullable Map<String, Bitmap> textures) {
            RuntimeShader s = new RuntimeShader(src);
            List<String> bound = new ArrayList<>();
            List<Object> shaders = new ArrayList<>();
            if (textures != null) for (Map.Entry<String, Bitmap> e : textures.entrySet()) {
                Bitmap b = e.getValue();
                if (b == null) continue;
                try {
                    // Stretched over iResolution in bind(), like the live page's texture(iImageN, p / iResolution).
                    BitmapShader bs = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    TEX_SIZES.put(bs, new float[]{Math.max(1, b.getWidth()), Math.max(1, b.getHeight())});
                    s.setInputShader(e.getKey(), bs);
                    bound.add(e.getKey());
                    shaders.add(bs);
                } catch (IllegalArgumentException ignored) {
                    // named in params but not declared by the program: nothing to bind
                }
            }
            return new Program(s, probe(s), bound.toArray(new String[0]), shaders.toArray());
        }

        private static int probe(RuntimeShader s) {
            int m = 0;
            try { s.setFloatUniform("iResolution", 1f, 1f); m |= U_RES; } catch (IllegalArgumentException ignored) {}
            try { s.setFloatUniform("iTime", 0f); m |= U_TIME; } catch (IllegalArgumentException ignored) {}
            try { s.setFloatUniform("iDark", 0f); m |= U_DARK; } catch (IllegalArgumentException ignored) {}
            try { s.setFloatUniform("iAccent", 0f, 0f, 0f, 0f); m |= U_ACCENT; } catch (IllegalArgumentException ignored) {}
            try { s.setFloatUniform("iInner", 0f); m |= U_INNER; } catch (IllegalArgumentException ignored) {}
            try { s.setFloatUniform("iOuter", 0f); m |= U_OUTER; } catch (IllegalArgumentException ignored) {}
            try { s.setFloatUniform("iProgress", 0f); m |= U_PROGRESS; } catch (IllegalArgumentException ignored) {}
            return m;
        }

        static void bind(Program p, float w, float h, float timeSec, boolean dark, int accentArgb,
                         float inner, float outer, float progress) {
            RuntimeShader s = (RuntimeShader) p.shader;
            int m = p.mask;
            if ((m & U_RES) != 0) s.setFloatUniform("iResolution", w, h);
            if (p.textures.length > 0 && (p.texW != w || p.texH != h)) {
                p.texW = w;
                p.texH = h;
                for (int i = 0; i < p.textures.length; i++) {
                    BitmapShader bs = (BitmapShader) p.textures[i];
                    android.graphics.Matrix mx = new android.graphics.Matrix();
                    // stretch the texture over the drawn area (its size is kept from when it was made)
                    float[] size = TEX_SIZES.get(bs);
                    if (size != null) mx.setScale(w / size[0], h / size[1]);
                    bs.setLocalMatrix(mx);
                    s.setInputShader(p.textureNames[i], bs);
                }
            }
            if ((m & U_TIME) != 0) {
                float t = timeSec % 3600f;
                s.setFloatUniform("iTime", t < 0 ? t + 3600f : t);
            }
            if ((m & U_DARK) != 0) s.setFloatUniform("iDark", dark ? 1f : 0f);
            if ((m & U_ACCENT) != 0) {
                float a = ((accentArgb >>> 24) & 0xff) / 255f;
                s.setFloatUniform("iAccent", ((accentArgb >> 16) & 0xff) / 255f * a,
                        ((accentArgb >> 8) & 0xff) / 255f * a, (accentArgb & 0xff) / 255f * a, a);
            }
            if ((m & U_INNER) != 0) s.setFloatUniform("iInner", inner);
            if ((m & U_OUTER) != 0) s.setFloatUniform("iOuter", outer);
            if ((m & U_PROGRESS) != 0) s.setFloatUniform("iProgress", progress);
        }
    }
}
