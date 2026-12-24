package ps.reso.instaeclipse.utils.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.Map;
import java.util.Set;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * Modern flavor (libxposed API 102): mirrors the companion's "instaeclipse_cache" prefs into the
 * framework's remote preferences group of the same name, which the hooked app reads through
 * {@code getRemotePreferences} ({@code ModernBackend#companionPrefs}) on a cold start. A full copy
 * when the framework service connects, then every change as it happens. The existing settings
 * code keeps writing the local prefs as before.
 */
public final class RemotePrefsMirror {

    private static final String TAG = "InstaEclipse|RemotePrefs";
    private static final String GROUP = "instaeclipse_cache";

    private static SharedPreferences local;
    private static volatile SharedPreferences remote;
    private static volatile XposedService service;
    /** Told when the framework connects or goes away (Home shows a different status with it). */
    private static final java.util.List<Runnable> CONNECT_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    // held strongly: SharedPreferences keeps its listeners weakly
    private static final SharedPreferences.OnSharedPreferenceChangeListener ON_CHANGE = (prefs, key) -> {
        SharedPreferences r = remote;
        if (r == null) return;
        try {
            if (key == null) copyAll(prefs, r); // the local file was cleared
            else copyKey(prefs, r, key);
        } catch (Throwable t) {
            Log.w(TAG, "mirror " + key + ": " + t);
        }
    };

    private RemotePrefsMirror() {}

    public static synchronized void start(Context context) {
        if (local != null) return;
        local = CommonUtils.companionCache(context);
        local.registerOnSharedPreferenceChangeListener(ON_CHANGE);
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(@NonNull XposedService service) {
                try {
                    SharedPreferences r = service.getRemotePreferences(GROUP);
                    copyAll(local, r);
                    remote = r;
                    RemotePrefsMirror.service = service;
                    for (Runnable l : CONNECT_LISTENERS) l.run();
                    if (ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) Log.i(TAG, "connected to " + service.getFrameworkName() + " " + service.getFrameworkVersion()
                            + " (API " + service.getApiVersion() + "), mirrored " + local.getAll().size() + " values");
                } catch (Throwable t) {
                    Log.w(TAG, "remote preferences unavailable: " + t);
                }
            }

            @Override
            public void onServiceDied(@NonNull XposedService service) {
                remote = null;
                RemotePrefsMirror.service = null;
                for (Runnable l : CONNECT_LISTENERS) l.run();
            }
        });
    }

    /** Runs {@code listener} (on the framework's thread) each time the framework connects or goes away. */
    public static void addConnectListener(Runnable listener) {
        CONNECT_LISTENERS.add(listener);
    }

    public static void removeConnectListener(Runnable listener) {
        CONNECT_LISTENERS.remove(listener);
    }

    /**
     * Whether the framework has {@code pkg} ticked for InstaEclipse; null without a framework or
     * when it can't say. A Binder call: not on the main thread.
     */
    @androidx.annotation.Nullable
    @androidx.annotation.WorkerThread
    public static Boolean inScope(String pkg) {
        XposedService s = service;
        if (s == null || pkg == null) return null;
        try {
            java.util.List<String> scope = s.getScope();
            return scope == null ? null : scope.contains(pkg);
        } catch (Throwable t) {
            Log.w(TAG, "scope unavailable: " + t);
            return null;
        }
    }

    /** True once the framework service connected and the settings are mirrored. */
    public static boolean isConnected() {
        return remote != null;
    }

    private static void copyAll(SharedPreferences from, SharedPreferences to) {
        SharedPreferences.Editor e = to.edit();
        e.clear();
        for (Map.Entry<String, ?> entry : from.getAll().entrySet()) put(e, entry.getKey(), entry.getValue());
        e.apply();
    }

    private static void copyKey(SharedPreferences from, SharedPreferences to, String key) {
        SharedPreferences.Editor e = to.edit();
        Object v = from.getAll().get(key);
        if (v == null) e.remove(key);
        else put(e, key, v);
        e.apply();
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor e, String key, Object v) {
        if (v instanceof String s) e.putString(key, s);
        else if (v instanceof Boolean b) e.putBoolean(key, b);
        else if (v instanceof Integer i) e.putInt(key, i);
        else if (v instanceof Long l) e.putLong(key, l);
        else if (v instanceof Float f) e.putFloat(key, f);
        else if (v instanceof Set<?> set) e.putStringSet(key, (Set<String>) set);
    }
}
