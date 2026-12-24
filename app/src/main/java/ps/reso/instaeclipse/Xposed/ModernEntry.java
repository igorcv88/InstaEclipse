package ps.reso.instaeclipse.Xposed;

import android.content.pm.ApplicationInfo;

import androidx.annotation.NonNull;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.BiFunction;

import dalvik.system.PathClassLoader;

import io.github.libxposed.api.XposedModule;
import ps.reso.instaeclipse.ota.HostBridge;
import ps.reso.instaeclipse.ota.Ota;
import ps.reso.instaeclipse.utils.core.KnownInstagrams;

/**
 * Entry for libxposed API 101/102 frameworks (Vector 2.2+), listed in
 * META-INF/xposed/java_init.list. Runs {@link Boot} from a verified over-the-air update when there
 * is one, else from the installed app.
 */
public class ModernEntry extends XposedModule {

    private String processName;
    private boolean started;

    public ModernEntry() {
        super();
    }

    @Override
    public void onModuleLoaded(@NonNull ModuleLoadedParam param) {
        processName = param.getProcessName();
        BackgroundVerifier.turnOff(this);
        // Only the built-in copy: under LSPosed/Vector (a patched copy that is also ticked there)
        // the hook would come before the first factory is made and keep Android's empty default,
        // so the patch loader and Instagram's own classes would never load.
        if (KnownInstagrams.builtIn(getModuleApplicationInfo().sourceDir)) PatchedAppInfoGuard.install(this);
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        String pkg = param.getPackageName();
        // Only Instagram's main process (any package name, see KnownInstagrams); the helpers
        // never show our features.
        if (started || !KnownInstagrams.isInstagramHost(pkg, param.getApplicationInfo())) return;
        if (processName != null && !processName.equals(pkg)) {
            // Except for the opt-in notification trace, which Module installs there and nothing else.
            if (!"1".equals(Module.debugProp("debug.instaeclipse.notif_trace"))) return;
            started = true;
            ApplicationInfo module = getModuleApplicationInfo();
            Boot.start(this, processName, module.sourceDir, module.nativeLibraryDir,
                    pkg, param.getClassLoader(), param.getApplicationInfo(), param.isFirstPackage());
            return;
        }
        started = true;
        ApplicationInfo self = getModuleApplicationInfo();
        // A patched copy (module built in) that is also ticked in LSPosed/Vector: the framework's
        // copy of us only sees the patch loader's class loader, not Instagram's code, so the
        // built-in one starts and this one stays out (no claim, no hooks).
        if (KnownInstagrams.patchedHost(param.getApplicationInfo()) && !KnownInstagrams.builtIn(self.sourceDir)) {
            if (ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) android.util.Log.i("InstaEclipse", "patched copy " + pkg + ": its built-in InstaEclipse starts, not this one");
            return;
        }
        // Two class loaders can still both get here (two built-in loads): only the first starts;
        // an update loaded below runs under this claim.
        if (!KnownInstagrams.claimProcess("ModernEntry " + pkg)) return;
        Ota.Picked update = Ota.pick(param.getApplicationInfo());
        if (update != null && !startUpdate(update, self, param)) update = null;
        if (update == null) Boot.start(this, processName, self.sourceDir, self.nativeLibraryDir,
                pkg, param.getClassLoader(), param.getApplicationInfo(), param.isFirstPackage());
        Ota.watch(param.getApplicationInfo(), update);
    }

    /** False when the update never got to run, so the installed code still can. */
    private boolean startUpdate(Ota.Picked update, ApplicationInfo self, PackageReadyParam param) {
        Method start;
        try {
            // Nothing but Android behind it: every class of the module comes from the update.
            start = new PathClassLoader(update.apk.getPath(), Object.class.getClassLoader()).loadClass(Boot.class.getName())
                    .getMethod("startUpdate", BiFunction.class, String.class, String.class, String.class,
                            String.class, ClassLoader.class, ApplicationInfo.class, boolean.class);
        } catch (Throwable t) {
            update.broken(t);
            return false;
        }
        HostBridge bridge = new HostBridge(this);
        try {
            start.invoke(null, bridge, processName, update.apk.getPath(), self.nativeLibraryDir,
                    param.getPackageName(), param.getClassLoader(), param.getApplicationInfo(), param.isFirstPackage());
            bridge.settle();
        } catch (Throwable t) {
            update.broken(t instanceof InvocationTargetException ? t.getCause() : t);
            // Take its hooks back out so the installed code runs instead. If one won't come off,
            // running the installed code too would double them, so this start stays as it is.
            boolean back = bridge.rollBack();
            Ota.error(back ? "update failed to start, rolled back to the installed code" : "update failed to start, couldn't roll back");
            return !back;
        }
        return true;
    }
}
