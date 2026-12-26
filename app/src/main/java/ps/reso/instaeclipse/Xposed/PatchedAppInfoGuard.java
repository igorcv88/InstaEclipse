package ps.reso.instaeclipse.Xposed;

import android.content.pm.ApplicationInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * Keeps a patched (no root) Instagram alive when Android updates its app info while it runs.
 *
 * Android sends a running app new app info when, for example, the wallpaper colours, the theme
 * or the navigation mode change. It then builds the app's component factory again from the
 * installed manifest, which in a patched Instagram names the patch loader's start class. That
 * class loads the loader's native library again, which is already loaded, so the process dies
 * ("Instagram keeps stopping", seen in the background message process). The factory the app
 * already runs with stays right, so it is kept. A normal install never gets here.
 *
 * Runs in every Instagram process, not only the main one.
 */
final class PatchedAppInfoGuard {
    private static final String TAG = "InstaEclipse";
    private static final String PATCH_START_CLASS = "org.lsposed.lspatch.metaloader.LSPAppComponentFactoryStub";

    private PatchedAppInfoGuard() {}

    @android.annotation.SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi"}) // Open to us once the framework has loaded the module; runs in Instagram, not under our target SDK.
    static void install(XposedInterface api) {
        try {
            Class<?> loadedApk = Class.forName("android.app.LoadedApk");
            Method create = loadedApk.getDeclaredMethod("createAppFactory", ApplicationInfo.class, ClassLoader.class);
            Field current = loadedApk.getDeclaredField("mAppComponentFactory");
            current.setAccessible(true);
            api.hook(create).intercept(chain -> {
                Object[] args = chain.getArgs().toArray();
                if (args.length > 0 && args[0] instanceof ApplicationInfo
                        && PATCH_START_CLASS.equals(((ApplicationInfo) args[0]).appComponentFactory)) {
                    Object running = current.get(chain.getThisObject());
                    if (running != null) {
                        if (ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) android.util.Log.i(TAG, "(InstaEclipse | Start): app info changed, kept the running component factory");
                        return running;
                    }
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            android.util.Log.w(TAG, "(InstaEclipse | Start): app info guard off: " + t);
        }
    }
}
