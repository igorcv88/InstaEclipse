package ps.reso.instaeclipse.utils.ipc;

import android.os.Bundle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Many settings to Instagram in one broadcast (a restore sends hundreds): the values ride in one
 * Bundle extra instead of one ACTION_UPDATE_PREF* broadcast per setting. Instagram applies each
 * entry the way it applies a single update and refreshes once at the end.
 *
 * <p>Big sets are split into several broadcasts so none comes near the Binder size limit.
 */
public final class PrefBatch {

    public static final String ACTION = "ps.reso.instaeclipse.ACTION_UPDATE_PREFS_BATCH";
    /** Bundle of key to Boolean / Integer / String. */
    public static final String EXTRA_PREFS = "prefs";
    /** Estimated bytes per broadcast; the Binder buffer is 1 MB for the whole process. */
    static final int MAX_BYTES = 200 * 1024;

    private PrefBatch() { }

    /** Rough parcel size of one entry: both strings as UTF-16 plus type and length words. */
    static int sizeOf(String key, Object value) {
        int size = 16 + 2 * key.length();
        if (value instanceof String) size += 2 * ((String) value).length();
        return size;
    }

    /**
     * Splits the values, in order, into parts of at most {@code maxBytes} (estimated). An entry
     * bigger than that goes alone. Entries that are not Boolean, Integer or String are left out.
     */
    public static List<Map<String, Object>> chunks(Map<String, Object> values, int maxBytes) {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, Object> part = new LinkedHashMap<>();
        int size = 0;
        for (Map.Entry<String, Object> e : values.entrySet()) {
            Object v = e.getValue();
            if (e.getKey() == null || !(v instanceof Boolean || v instanceof Integer || v instanceof String)) continue;
            int s = sizeOf(e.getKey(), v);
            if (!part.isEmpty() && size + s > maxBytes) {
                out.add(part);
                part = new LinkedHashMap<>();
                size = 0;
            }
            part.put(e.getKey(), v);
            size += s;
        }
        if (!part.isEmpty()) out.add(part);
        return out;
    }

    public static List<Map<String, Object>> chunks(Map<String, Object> values) {
        return chunks(values, MAX_BYTES);
    }

    public static Bundle pack(Map<String, Object> values) {
        Bundle b = new Bundle();
        for (Map.Entry<String, Object> e : values.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Boolean) b.putBoolean(e.getKey(), (Boolean) v);
            else if (v instanceof Integer) b.putInt(e.getKey(), (Integer) v);
            else if (v instanceof String) b.putString(e.getKey(), (String) v);
        }
        return b;
    }

    /**
     * The settings in a received batch that a single update would also accept (known key, right
     * type, see {@link ModuleReplies#isPreferenceValue}); anything else is dropped.
     */
    public static Map<String, Object> unpack(Bundle b) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (b == null) return out;
        for (String key : b.keySet()) {
            Object v;
            try {
                v = b.get(key);
            } catch (RuntimeException badParcel) {
                continue;
            }
            if ((v instanceof Boolean || v instanceof Integer || v instanceof String)
                    && ModuleReplies.isPreferenceValue(key, v)) out.put(key, v);
        }
        return out;
    }
}
