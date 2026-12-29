package ps.reso.instaeclipse.Xposed;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;

import androidx.core.content.ContextCompat;

import org.luckypray.dexkit.DexKitBridge;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import ps.reso.instaeclipse.xposedcompat.XC_MethodHook;
import ps.reso.instaeclipse.xposedcompat.XposedBridge;
import ps.reso.instaeclipse.xposedcompat.XposedHelpers;
import ps.reso.instaeclipse.xposedcompat.XC_LoadPackage;
import ps.reso.instaeclipse.mods.ads.AdBlocker;
import ps.reso.instaeclipse.mods.feed.FeedPhotoZoomHook;
import ps.reso.instaeclipse.mods.location.LocationSpoofHook;
import ps.reso.instaeclipse.utils.log.Logging;
import ps.reso.instaeclipse.mods.media.ForceReelQualityHook;
import ps.reso.instaeclipse.mods.feed.HideSuggestedFeedItemsHook;
import ps.reso.instaeclipse.mods.ads.TrackingLinkDisable;
import ps.reso.instaeclipse.mods.devops.BuildExpiredPopupHook;
import ps.reso.instaeclipse.mods.devops.DevOptionsUnlockHook;
import ps.reso.instaeclipse.mods.ghost.GhostChannelMarkAsReadHook;
import ps.reso.instaeclipse.mods.ghost.GhostDMMarkAsReadHook;
import ps.reso.instaeclipse.mods.ghost.GhostDMSeenHook;
import ps.reso.instaeclipse.mods.ghost.GhostEphemeralKeepHook;
import ps.reso.instaeclipse.mods.ghost.GhostPermanentViewHook;
import ps.reso.instaeclipse.mods.ghost.ViewOnceBadgeHook;
import ps.reso.instaeclipse.mods.ghost.KeepUnsentMessagesHook;
import ps.reso.instaeclipse.mods.ghost.GhostScreenshotDetectionHook;
import ps.reso.instaeclipse.mods.ghost.GhostStorySeenHook;
import ps.reso.instaeclipse.mods.ghost.GhostTypingIndicatorHook;
import ps.reso.instaeclipse.mods.ghost.GhostViewOnceHook;
import ps.reso.instaeclipse.mods.ghost.ScreenshotPermissionHook;
import ps.reso.instaeclipse.mods.media.FeedVideoDownloadHook;
import ps.reso.instaeclipse.mods.media.PostDownloadContextMenuHook;
import ps.reso.instaeclipse.mods.media.ProfilePicDownloadHook;
import ps.reso.instaeclipse.mods.media.ReelDownloadHook;
import ps.reso.instaeclipse.mods.media.StoryDownloadHook;
import ps.reso.instaeclipse.mods.misc.CommentCopyHook;
import ps.reso.instaeclipse.mods.misc.CaptionCopyContextMenuHook;
import ps.reso.instaeclipse.mods.misc.DisableDoubleTapLikeHook;
import ps.reso.instaeclipse.mods.misc.DisableStoryFlippingHook;
import ps.reso.instaeclipse.mods.misc.DisableVideoAutoPlayHook;
import ps.reso.instaeclipse.mods.misc.StoryMentionHook;
import ps.reso.instaeclipse.mods.network.IGNetworkInterceptor;
import ps.reso.instaeclipse.mods.ui.UIHookManager;
import ps.reso.instaeclipse.mods.ui.theme.IgThemeEngine;
import ps.reso.instaeclipse.mods.ui.theme.IgThemeHook;
import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.KnownInstagrams;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureManager;
import ps.reso.instaeclipse.utils.log.ModuleLog;


@SuppressLint("UnsafeDynamicallyLoadedCode")
/**
 * The module's bootstrap, shared by both entry points: {@code LegacyEntry} (assets/xposed_init,
 * legacy frameworks) and {@code ModernEntry} (META-INF/xposed/java_init.list, libxposed 102).
 * It references no framework API itself, so it loads on either. See docs/xposed-api-102.
 */
public class Module {
    /** Read from hook/runtime threads, written once by the sweep thread: volatile + synchronized init. */
    public static volatile DexKitBridge dexKitBridge;
    /** Cap on DexKit's native parallel query threads (see initDexKitBridge). */
    private static final int DEXKIT_MAX_THREADS = 4;
    public static ClassLoader hostClassLoader;
    private static android.content.pm.ApplicationInfo hostAppInfo;
    /** Set once the background feature sweep has been started; attach must never start it twice. */
    private static final java.util.concurrent.atomic.AtomicBoolean featureSweepStarted =
            new java.util.concurrent.atomic.AtomicBoolean();
    /** Startup segment the guard marker covers: DexKit load/create + the whole feature sweep. */
    private static final String DEXKIT_SEGMENT = "DexKitInit";
    public static String moduleSourceDir;
    private static String moduleLibDir;
    /** An update's last resort for DexKit: the installed app's library folder (see {@link #setUpdatePaths}). */
    private static String installedLibDir;

    // for dev usage
    /*
    public static void showToast(final String text) {
        new Handler(Looper.getMainLooper()).post(() -> ps.reso.instaeclipse.utils.toast.IeToast.makeText(AndroidAppHelper.currentApplication().getApplicationContext(), text, Toast.LENGTH_LONG).show());
    }
    */

    /**
     * An over-the-air update: its Java side and DexKit's native library must be the same version,
     * so the library comes out of the update's own APK. The installed app's copy is used only when
     * that fails.
     */
    public static void setUpdatePaths(String apkPath, String installedNativeLibDir) {
        setModulePaths(apkPath, null);
        installedLibDir = installedNativeLibDir;
    }

    /** The module APK, and its native library folder when the framework knows it (else derived). */
    public static void setModulePaths(String apkPath, String nativeLibDir) {
        moduleSourceDir = apkPath;
        ps.reso.instaeclipse.xposedcompat.ModuleResources.setApkPath(apkPath);
        if (nativeLibDir != null && new java.io.File(nativeLibDir, "libdexkit.so").exists()) {
            moduleLibDir = nativeLibDir;
            return;
        }

        String abi = Build.SUPPORTED_ABIS[0];
        String abiFolder;
        if (abi.equalsIgnoreCase("arm64-v8a")) abiFolder = "arm64";
        else if (abi.equalsIgnoreCase("armeabi-v7a") || abi.equalsIgnoreCase("armeabi") || abi.equalsIgnoreCase("armv8i"))
            abiFolder = "arm";
        else if (abi.equalsIgnoreCase("x86")) abiFolder = "x86";
        else if (abi.equalsIgnoreCase("x86_64")) abiFolder = "x86_64";
        else abiFolder = abi;

        moduleLibDir = moduleSourceDir.substring(0, moduleSourceDir.lastIndexOf("/")) + "/lib/" + abiFolder;
    }

    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        // Ensure preferences are loaded


        // Hook into Instagram and its clones
        // Debug kill switch: `adb shell setprop debug.instaeclipse.off 1` loads the module but
        // installs no hooks (isolates crashes to the framework vs. this module).
        // Any Instagram, also a copy under a name of the user's choice (KnownInstagrams). The one
        // start per process (KnownInstagrams.claimProcess) is decided by ModernEntry before it
        // gets here, so an over-the-air update's own copy of this class still runs.
        boolean host = KnownInstagrams.isInstagramHost(lpparam.packageName, lpparam.appInfo);
        if (host && "1".equals(debugProp("debug.instaeclipse.off"))) {
            android.util.Log.i("InstaEclipse", "debug.instaeclipse.off=1 -> no hooks installed");
            return;
        }
        if (host) {
            // Normal features run only in the main app process: Instagram's helper processes never
            // show them. The opt-in notification diagnostic also observes helper processes (including
            // ":fbns"), where Instagram can publish push notifications without the main process running.
            if (lpparam.processName != null && !lpparam.processName.equals(lpparam.packageName)) {
                if ("1".equals(debugProp("debug.instaeclipse.notif_trace"))) {
                    try {
                        new ps.reso.instaeclipse.mods.extras.NotificationReplayTraceHook().install();
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | NotifTrace) helper-process install failed: " + t);
                    }
                }
                return;
            }
            // A legacy framework is not supported: say so once and install nothing.
            // ModuleLog.line also writes android.util.Log, so
            // this single call is the one error line; return before any install attempt.
            if (ps.reso.instaeclipse.xposedcompat.XposedBridge.isLegacyUnsupported()) {
                ModuleLog.line("(InstaEclipse): legacy Xposed framework is unsupported in 1.0.0 - libxposed API 102 is required; no hooks installed");
                // C-18 best effort: register ONLY the prefs-ping responder (no feature
                // hooks) so the companion can tell legacy-unsupported apart from
                // "Instagram not running". Needs an Application context, which does
                // not exist yet at load-package time, so it comes from a single
                // Application.attach hook on the dual (xposedcompat) backend - the
                // same backend LegacyEntry selected. Any failure leaves the
                // skip-all behaviour above untouched.
                // Not when another class loader's copy of the module already runs here (a copy
                // with the module built in): it answers the ping itself.
                if (KnownInstagrams.claimedBy() == null) registerLegacyFrameworkSignal();
                return;
            }
            // Earliest point: catches crashes during our own hook setup too.
            ps.reso.instaeclipse.utils.crash.CrashReporter.install(lpparam.packageName);
            ModuleLog.line("(InstaEclipse): Xposed backend: " + ps.reso.instaeclipse.xposedcompat.XposedBridge.backend().name());
            // The LSPatch embedding makes a few IG classes fail runtime verification on some
            // launches; those linkage errors are contained instead of killing the process.
            ps.reso.instaeclipse.utils.crash.LinkageShield.install();
            // No root: keep the in-app browser off Helium, whose isolated sandbox processes
            // cannot load Instagram's classes from a patched apk.
            ps.reso.instaeclipse.mods.core.NoRootBrowserHook.install(lpparam.classLoader);
            ps.reso.instaeclipse.mods.core.CloneResources.install(lpparam.packageName);
            try {
                // DexKit is created lazily inside the background sweep (see
                // initDexKitBridge): create() parses the host APK and is documented as
                // time-consuming, and a native abort inside it is exactly what the
                // startup guard's in-flight marker exists to blame. Nothing before the
                // sweep touches the bridge - the attach-time lifecycle hooks are
                // reflection-only.
                hostAppInfo = lpparam.appInfo;
                // Use the target app's ClassLoader
                hostClassLoader = lpparam.classLoader;

                // Call the method to hook the target app
                hookInstagram(lpparam);

            } catch (Throwable e) {
                // Throwable, not just Exception: a linkage failure raised while
                // registering the attach hook must not escape into the host process.
                ModuleLog.error("(InstaEclipse): Failed to initialize for " + lpparam.packageName + ": " + e.getMessage());
            }
        }
    }

    /** DexKitCache key set once every feature hook has been installed for this IG version. */
    private static final String CACHE_COMPLETE_KEY = "InstallComplete";
    /** Sweep staging clock: start of the current sweep / of the current group (sweep thread only). */
    private static long sweepStartMs, sweepGroupStartMs;

    /**
     * Logs how long the hook group ending here took (and the sweep total), then writes a
     * persisted checkpoint so an interrupted sweep's resolved queries survive the kill
     * instead of being re-scanned from zero next launch. Hooks themselves are re-installed
     * every process by design; the checkpoint protects the expensive query results, which
     * {@link DexKitCache#flush()} commits to disk at each group boundary.
     */
    private static void sweepGroupDone(String stage) {
        long now = android.os.SystemClock.elapsedRealtime();
        ModuleLog.line("(InstaEclipse): sweep group " + stage + " took "
                + (now - sweepGroupStartMs) + " ms (total " + (now - sweepStartMs) + " ms)");
        sweepGroupStartMs = now;
        DexKitCache.saveCheckpoint(CACHE_COMPLETE_KEY, CACHE_COMPLETE_VALUE, stage);
        DexKitCache.flush();
    }
    /** ...by this module build: a new build can bring new lookups, so its first launch is a cold
     *  one too (the old "1" marker predates DexKitQueryCache, whose entries that launch fills). */
    private static final String CACHE_COMPLETE_VALUE = String.valueOf(ps.reso.instaeclipse.BuildConfig.VERSION_CODE)
            + (ps.reso.instaeclipse.BuildConfig.OTA_NUMBER == 0 ? "" : "." + ps.reso.instaeclipse.BuildConfig.OTA_NUMBER);

    /** Part of Instagram's code is outside what DexKit searched: "not found" is no proof then. */
    private static volatile boolean dexKitMissesSplits;

    /**
     * Loads libdexkit and creates the bridge, once, on the sweep's background thread.
     * DexKit 2.0.7 (pinned in gradle/libs.versions.toml) has exactly this shape upstream:
     * {@code DexKitBridge.create(apkPath)} is the documented entry point, and its only other
     * overloads take raw dex bytes or a ClassLoader + useMemoryDexFile flag - there is no
     * fail-soft boolean mode to switch to. Fail-soft therefore lives here: any throw, or a
     * bridge whose native token never initialised ({@code !isValid()}), leaves
     * {@link #dexKitBridge} null and the sweep degrades per-hook instead of aborting startup.
     * The caller wraps this in the startup guard's in-flight segment, so a native abort
     * inside create() is blamed on the segment at the next start.
     *
     * @return true when a usable bridge exists afterwards.
     */
    private static synchronized boolean initDexKitBridge() {
        if (dexKitBridge != null) return dexKitBridge.isValid();
        try {
            loadDexKit(hostAppInfo);
            DexKitBridge created = DexKitBridge.create(hostAppInfo.sourceDir);
            if (created == null || !created.isValid()) {
                ModuleLog.line("(InstaEclipse): DexKitBridge.create returned an invalid bridge");
                dexKitBridge = null;
                return false;
            }
            // DexKit parallelises scans natively; cap the pool so a cold sweep cannot
            // oversubscribe a small phone (and so the count is a chosen constant, not
            // whatever the native default happens to be).
            int threads = Math.min(DEXKIT_MAX_THREADS,
                    Math.max(1, Runtime.getRuntime().availableProcessors()));
            created.setThreadNum(threads);
            // create(String) opens only the base APK. Instagram installs with split APKs put
            // some dex files in the splits, so verify what was actually loaded: getDexNum()
            // plus the split count from the host info. A splits>0 / dexNum==1 result means
            // split dex files are NOT covered by this bridge (logged, not fatal - lookups
            // that miss degrade per-hook). DexKit 2.0.7 has no multi-path create(String).
            int dexNum = -1;
            try { dexNum = created.getDexNum(); } catch (Throwable ignored) {}
            int splits = hostAppInfo.splitSourceDirs == null ? 0 : hostAppInfo.splitSourceDirs.length;
            ModuleLog.line("(InstaEclipse): DexKitBridge ready threads=" + threads
                    + " dexNum=" + dexNum + " splits=" + splits);
            dexKitMissesSplits = splits > 0 && dexNum == 1;
            if (dexKitMissesSplits) {
                ModuleLog.line("(InstaEclipse): WARNING host has " + splits
                        + " split APK(s) but bridge loaded only the base dex (dexNum=1)");
            }
            dexKitBridge = created;
            // 457 string-table lookups need the APK path to read switch
            // tables (the offline harness inits this too - without it
            // table fallbacks like MaxUploadQuality never resolve).
            ps.reso.instaeclipse.utils.core.StringTables.init(hostAppInfo.sourceDir);
            return true;
        } catch (Throwable e) {
            ModuleLog.error("(InstaEclipse): Failed to initialize DexKitBridge: " + e.getMessage());
            dexKitBridge = null;
            return false;
        }
    }

    /** Startup-guard key: Instagram versionCode + module build (versionCode + git sha). */
    private static String startupBuildKey(Context context) {
        String ig = "?";
        try {
            ig = String.valueOf(context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).getLongVersionCode());
        } catch (Throwable ignored) {
            // Stable fallback: the key stays consistent across launches and still
            // resets on a module build change via VERSION_CODE + GIT_SHA below.
        }
        return ig + "|" + ps.reso.instaeclipse.BuildConfig.VERSION_CODE
                + "." + ps.reso.instaeclipse.BuildConfig.OTA_NUMBER
                + "|" + ps.reso.instaeclipse.BuildConfig.GIT_SHA;
    }

    /**
     * Loads DexKit's native library whichever way this module was installed.
     *
     * Under a normal Xposed install the module APK is on disk and the platform has extracted its
     * libraries to {@code <app>/lib/<shortAbi>/}, which is what {@link #moduleLibDir} points at.
     * Under LSPatch the module is a copied APK with the libraries still inside it
     * ({@code …apk!/lib/<abi>/}), so the extracted path does not exist. Try the framework's own
     * library lookup first, then copy the library out of the module APK and load that.
     */
    private static void loadDexKit(android.content.pm.ApplicationInfo appInfo) {
        File extracted = moduleLibDir != null ? new File(moduleLibDir, "libdexkit.so") : null;
        if (extracted != null && extracted.isFile()) {
            System.load(extracted.getAbsolutePath());
            return;
        }

        try {
            System.loadLibrary("dexkit");
            return;
        } catch (Throwable ignored) {
            // The module classloader of some loaders does not map the APK's libraries.
        }

        Set<String> packaged = packagedDexKitAbis();
        // A directory install (or an unreadable module APK) gives no packaged-ABI list here.
        // Try every process-compatible device ABI so the extraction attempt reports the real
        // missing path instead of a vague "no candidate" error.
        Set<String> available = packaged.isEmpty()
                ? new LinkedHashSet<>(java.util.Arrays.asList(Build.SUPPORTED_ABIS))
                : packaged;
        List<String> candidates = DexKitAbi.candidates(
                Build.SUPPORTED_ABIS, available, android.os.Process.is64Bit());
        if (candidates.isEmpty()) {
            if (loadInstalledDexKit()) return;
            throw new UnsatisfiedLinkError("no compatible libdexkit.so in " + moduleSourceDir
                    + " (device ABIs " + java.util.Arrays.toString(Build.SUPPORTED_ABIS)
                    + ", packaged " + packaged + ")");
        }

        List<String> failures = new ArrayList<>();
        for (String abi : candidates) {
            try {
                File library = extractDexKit(abi, appInfo);
                library.setReadable(true, true);
                library.setExecutable(true, true);
                // Android 17 refuses to load a library the app could still change.
                if (!library.setWritable(false, false)) library.setReadOnly();
                System.load(library.getAbsolutePath());
                ModuleLog.line("(InstaEclipse) libdexkit.so loaded for " + abi
                        + " (pageSize=" + pageSizeBytes() + ") from " + library);
                return;
            } catch (Throwable failure) {
                // A foreign-bitness or unreadable variant can fail; try the next packaged ABI
                // the process supports before giving up.
                failures.add(abi + ": " + failure);
            }
        }
        if (loadInstalledDexKit()) return;
        throw new UnsatisfiedLinkError(
                "libdexkit.so could not be loaded from " + moduleSourceDir
                        + " (pageSize=" + pageSizeBytes() + "); tried " + failures);
    }

    /** An update whose own library couldn't be loaded: the installed app's, if it has one. */
    private static boolean loadInstalledDexKit() {
        File installed = installedLibDir != null ? new File(installedLibDir, "libdexkit.so") : null;
        if (installed == null || !installed.isFile()) return false;
        try {
            System.load(installed.getAbsolutePath());
            ModuleLog.line("(InstaEclipse) libdexkit.so of the installed app loaded for this update");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Page size for the 16 KB compatibility diagnostics; -1 when the platform call is unavailable. */
    private static long pageSizeBytes() {
        try {
            return android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** ABI directories inside this module APK that carry DexKit's native library. */
    private static Set<String> packagedDexKitAbis() {
        Set<String> abis = new LinkedHashSet<>();
        if (moduleSourceDir == null) return abis;
        try (ZipFile apk = new ZipFile(moduleSourceDir)) {
            Enumeration<? extends ZipEntry> entries = apk.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (!name.startsWith("lib/") || !name.endsWith("/libdexkit.so")) continue;
                String[] parts = name.split("/");
                if (parts.length == 3) abis.add(parts[1]);
            }
        } catch (Throwable ignored) {
            // Not a zip (directory install) or unreadable: the caller reports the mismatch.
        }
        return abis;
    }

    /** Copies the requested ABI's library out of the module APK (idempotent). */
    private static File extractDexKit(String abi, android.content.pm.ApplicationInfo appInfo) throws java.io.IOException {
        File dir = new File(appInfo.dataDir, "code_cache/instaeclipse");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new java.io.IOException("cannot create " + dir);
        }
        try (ZipFile apk = new ZipFile(moduleSourceDir)) {
            ZipEntry entry = apk.getEntry("lib/" + abi + "/libdexkit.so");
            if (entry == null) {
                throw new java.io.FileNotFoundException("lib/" + abi + "/libdexkit.so in " + moduleSourceDir);
            }
            // Include the entry CRC in the extracted name: a module update must not keep loading
            // a lib copied from the previous APK. In particular, a pre-16 KB lib cached here
            // would keep failing on a 16 KB-page device even after the bundle was fixed.
            File library = new File(dir,
                    "libdexkit-" + abi + "-" + Long.toHexString(entry.getCrc()) + ".so");
            if (!library.isFile() || library.length() == 0) {
                File temp = new File(dir, library.getName() + ".tmp");
                try (InputStream in = apk.getInputStream(entry);
                        OutputStream out = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[64 * 1024];
                    for (int read = in.read(buffer); read != -1; read = in.read(buffer)) {
                        out.write(buffer, 0, read);
                    }
                }
                if (!temp.renameTo(library)) {
                    java.nio.file.Files.move(
                            temp.toPath(), library.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return library;
        }
    }

    private static java.util.Set<String> skipped, kept;

    /** Debug bisect switch: `setprop debug.instaeclipse.skip A,B` skips those hook installs. */
    public static boolean skip(String name) {
        if (!ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) return false;
        if (skipped == null) {
            skipped = new java.util.HashSet<>();
            for (String prop : new String[]{"skip", "skip2", "skip3", "skip4", "skip5", "skip6"}) // props max 91 chars each
                for (String k : debugProp("debug.instaeclipse." + prop).split(",")) if (!k.trim().isEmpty()) skipped.add(k.trim());
            if (!skipped.isEmpty()) ModuleLog.line("(InstaEclipse) debug skip: " + skipped);
            // `setprop debug.instaeclipse.only A,B` (and only2..only6) installs only those hooks; "-" = none.
            for (String prop : new String[]{"only", "only2", "only3", "only4", "only5", "only6"})
                for (String k : debugProp("debug.instaeclipse." + prop).split(",")) if (!k.trim().isEmpty()) {
                    if (kept == null) kept = new java.util.HashSet<>();
                    kept.add(k.trim());
                }
            if (kept != null) ModuleLog.line("(InstaEclipse) debug only: " + kept);
        }
        if (kept != null && !kept.contains(name)) return true;
        return skipped.contains(name);
    }

    /**
     * Reads a system property (debug switches); empty string when unavailable. Test builds only:
     * in the stable build every switch reads as unset, and the check below is compiled out.
     */
    public static String debugProp(String key) {
        if (!ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) return "";
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key);
            return v instanceof String ? (String) v : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private void hookInstagram(XC_LoadPackage.LoadPackageParam lpparam) {
        // Debug A/B switch for perf baselines: `setprop debug.instaeclipse.off 1` installs nothing.
        if ("1".equals(debugProp("debug.instaeclipse.off"))) {
            ModuleLog.line("(InstaEclipse) debug off: no hooks installed");
            return;
        }

        try {


            XposedHelpers.findAndHookMethod("android.app.Application", lpparam.classLoader, "attach", Context.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                    // Install CommentCopyButtonHook BEFORE Instagram's Application.attach() runs
                    // so we catch any ViewBinding pre-inflation that happens during attach()
                    Context context = (Context) param.args[0];
                    if (param.thisObject instanceof android.app.Application app)
                        ps.reso.instaeclipse.xposedcompat.AndroidAppHelper.setCurrentApplication(app);
                    SettingsManager.init(context);
                    SettingsManager.loadAllFlags(context);
                    ps.reso.instaeclipse.utils.core.IgNames.init(context);

                    // Before Instagram reads anything about the device; a change applies on the next start.
                    ps.reso.instaeclipse.mods.misc.DeviceSpoofHook.apply(lpparam.classLoader);
                    ps.reso.instaeclipse.mods.misc.DeviceSpoofHook.syncOverrides(context);
                    // Hidden online status: the first presence write comes before the background sweep.
                    try {
                        if (!skip("interceptor")) IGNetworkInterceptor.installEarly(lpparam.classLoader);
                    } catch (Throwable th) {
                        ModuleLog.error("(InstaEclipse | Interceptor early): ❌ " + th);
                    }

                    // Init DexKit cache - invalidates when IG *or* the InstaEclipse module
                    // build changes, so new matchers are not skipped via stale descriptors.
                    // Must run before any hook that calls DexKitCache.isCacheValid().
                    try {
                        android.content.pm.PackageInfo pi =
                                context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                        long vc = pi.getLongVersionCode();
                        DexKitCache.init(context, String.valueOf(vc), CACHE_COMPLETE_VALUE);
                        // Seed-test switch: adb shell setprop debug.instaeclipse.clearcache 1
                        // wipes the runtime cache first, so the bundled seed is exercised exactly
                        // like a fresh install. Never runs unless the property is set.
                        if ("1".equals(debugProp("debug.instaeclipse.clearcache"))) {
                            DexKitCache.clearCache();
                            DexKitCache.init(context, String.valueOf(vc), CACHE_COMPLETE_VALUE);
                        }
                    } catch (Throwable e) {
                        ModuleLog.error("(DexKitCache) ❌ init failed: " + e.getMessage());
                    }

                    // A copy under its own name: Instagram's written-out names point at the copy.
                    try {
                        if (!skip("CloneSelfHook")) ps.reso.instaeclipse.mods.core.CloneSelfHook.install(context);
                    } catch (Throwable th) {
                        ModuleLog.error("(InstaEclipse | Copy): ❌ " + th);
                    }

                    // A link that cold-starts Instagram is handed on before the background sweep.
                    try {
                        if (!skip("SelfTrustHook")) ps.reso.instaeclipse.mods.core.SelfTrustHook.installEarly(lpparam.classLoader);
                    } catch (Throwable th) {
                        ModuleLog.error("(InstaEclipse | SelfTrust early): ❌ " + th);
                    }

                    // Settings entry (long-press the search pill) lives on the main activity's
                    // onCreate/onResume. Install those reflection-only hooks NOW: the background
                    // DexKit sweep can take minutes on a cold cache, and until it reached the
                    // sweep the entry would not exist at all. Only the DexKit bottom-sheet half
                    // waits for the sweep (UIHookManager.mainActivity); the lifecycle half is
                    // guarded inside UIHookManager, so the sweep call later is a no-op.
                    try {
                        if (!skip("instagramUI")) new UIHookManager().installLifecycleHooks(lpparam.classLoader);
                    } catch (Throwable th) {
                        ModuleLog.error("(InstaEclipse | InstagramUI early): ❌ Failed to hook: " + th);
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);

                    // Setup context, preferences
                    Context context = (Context) param.args[0];
                    // Register the protected companion bridge before any optional sync, cache, or
                    // DexKit work. A startup failure must not make diagnostics and settings IPC
                    // silently unavailable.
                    registerSyncReceiver(context);
                    if (ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) ps.reso.instaeclipse.utils.i18n.ResourceDiagnostics.runOnce(context);
                    // Keep our own strings and icons open, so updating the module while Instagram
                    // runs doesn't leave the menu blank.
                    ps.reso.instaeclipse.compat.XModuleResources.preload(moduleSourceDir);
                    SettingsManager.init(context);
                    // Settings changed in the companion while Instagram wasn't running.
                    ps.reso.instaeclipse.utils.core.CompanionSync.pull(context);
                    SettingsManager.loadAllFlags(context);
                    if (!skip("GlassTabBarHook")) ps.reso.instaeclipse.mods.ui.GlassTabBarHook.installEarly(context.getClassLoader());
                    // Custom theme: its hooks need no DexKit, so put them in before the first screen
                    // is drawn. From the background sweep they came seconds late and the theme only
                    // showed after the next screen change.
                    try {
                        if (!skip("IgThemeHook")) new IgThemeHook().install(context.getClassLoader());
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Theme): early install failed: " + t);
                    }
                    // Custom font: no DexKit needed either. Instagram loads its fonts and the
                    // system ones while it starts; from the background sweep we came after some of
                    // them and DM text kept the default font on fast phones.
                    try {
                        if (!skip("CustomFontHook")) new ps.reso.instaeclipse.mods.ui.CustomFontHook().install(context.getClassLoader());
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | CustomFont): early install failed: " + t);
                    }
                    try {
                        ps.reso.instaeclipse.ui.wallpaper.OwnPicker.install();
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Wallpaper): picker install failed: " + t);
                    }
                    // Downloaded cosmetics: moved choices and chosen items that aren't downloaded yet.
                    try {
                        ps.reso.instaeclipse.ui.cosmetics.Cosmetics.start(context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Cosmetics): start failed: " + t);
                    }
                    // Allow screenshots: framework hooks only, no DexKit. In the background sweep it
                    // was lost whenever the startup guard paused the sweep, and windows made before
                    // the sweep got there kept FLAG_SECURE.
                    try {
                        if (!skip("ScreenshotPermissionHook")) new ScreenshotPermissionHook().install(context.getClassLoader());
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ScreenshotPermission): early install failed: " + t);
                    }
                    // ...and the other way: bring the companion's copy up to date with changes
                    // made in this menu (newer side wins per key, see PrefsMerge).
                    ps.reso.instaeclipse.utils.core.CompanionSync.pushAsync(context);
                    // Leave the diagnostics report with the app, for when Instagram can't answer.
                    ps.reso.instaeclipse.utils.core.DiagnosticsMemory.sendAfterStart(context, () -> diagnosticReport(context));
                    // ...and while it sat frozen in the background: check again on every resume.
                    if (param.thisObject instanceof android.app.Application) {
                        ps.reso.instaeclipse.utils.ghost.CurrentConversation.registerApplication((android.app.Application) param.thisObject);
                        ((android.app.Application) param.thisObject).registerActivityLifecycleCallbacks(
                                new android.app.Application.ActivityLifecycleCallbacks() {
                                    @Override public void onActivityResumed(android.app.Activity a) {
                                        ps.reso.instaeclipse.mods.ui.UIHookManager.noteResumed(a);
                                        ps.reso.instaeclipse.utils.core.CompanionSync.pullAsync(a);
                                        ps.reso.instaeclipse.utils.core.DiagnosticsMemory.sendSoon(a, () -> diagnosticReport(a));
                                    }
                                    @Override public void onActivityCreated(android.app.Activity a, Bundle b) {}
                                    @Override public void onActivityStarted(android.app.Activity a) {}
                                    @Override public void onActivityPaused(android.app.Activity a) {}
                                    @Override public void onActivityStopped(android.app.Activity a) {}
                                    @Override public void onActivitySaveInstanceState(android.app.Activity a, Bundle b) {}
                                    @Override public void onActivityDestroyed(android.app.Activity a) {}
                                });
                    }

                    // In-app log viewer: every ModuleLog.line(...) call across the hook codebase
                    // appends to this buffer, which the companion app can read via IPC.
                    Logging.init(context, "instaeclipse_module.log");
                    logSessionBanner(context);
                    ps.reso.instaeclipse.utils.ipc.CompanionTrust.prepare(context);
                    // Mirror the buffer into a file owned by the companion app (LogMirrorProvider)
                    // so its Logs tab works even when Instagram is backgrounded or killed.
                    Logging.enableMirror(context);
                    // Hand pending/previous-session crash reports to the companion.
                    ps.reso.instaeclipse.utils.crash.CrashReporter.onAppReady(context);

                    // Pull downloader path from companion app's cache so it's available even
                    // when Instagram was started without ever receiving the sync broadcast.
                    try {
                        String path = ps.reso.instaeclipse.xposedcompat.CompanionPrefs.getString("downloaderCustomPath", "");
                        String uri  = ps.reso.instaeclipse.xposedcompat.CompanionPrefs.getString("downloaderCustomUri",  "");
                        if (!path.isEmpty()) FeatureFlags.downloaderCustomPath = path;
                        if (!uri.isEmpty())  FeatureFlags.downloaderCustomUri  = uri;
                    } catch (Throwable ignored) {
                    }

                    // Build-expired lockout runs inside InstagramMainActivity.onCreate, before the
                    // background DexKit sweep finishes. Install the modal-intent guard and any
                    // cached lockout hooks now so cold and warm launches both block it in time.
                    try {
                        if (!skip("BuildExpiredPopupHook")) BuildExpiredPopupHook.installEarly(lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | BuildExpired early): ❌ " + t);
                    }

                    FeatureManager.refreshFeatureStatus(); // Update internal feature states


                    try {
                        UIHookManager.registerConfigImportReceiver(context);
                    } catch (Throwable e) {
                        ModuleLog.error("(InstaEclipse | ImportReceiver): ❌ " + e.getMessage());
                    }
                    try {
                        UIHookManager.registerSettingsRestoreReceiver(context);
                        UIHookManager.registerToastRelayReceiver(context);
                        ps.reso.instaeclipse.mods.media.DataBackup.registerRestoreReceiver(context);
                        ps.reso.instaeclipse.fullbackup.InstagramSide.register(context);
                    } catch (Throwable e) {
                        ModuleLog.error("(InstaEclipse | RestoreReceiver): ❌ " + e.getMessage());
                    }
                    try {
                        ps.reso.instaeclipse.mediacenter.MediaGrants.register(context);
                    } catch (Throwable e) {
                        ModuleLog.error("(InstaEclipse | MediaCenter): ❌ " + e.getMessage());
                    }
                    final Runnable installFeatureHooks = () -> {
                    sweepStartMs = android.os.SystemClock.elapsedRealtime();
                    sweepGroupStartMs = sweepStartMs;
                    String resumedStage = DexKitCache.checkpointStage(
                            DexKitCache.loadString(CACHE_COMPLETE_KEY), CACHE_COMPLETE_VALUE);
                    if (resumedStage != null) {
                        // A previous process died mid-sweep. Its resolved queries were
                        // flushed at each group checkpoint; this process re-installs the
                        // hooks (required every process) from those persisted results.
                        ModuleLog.line("(InstaEclipse): resuming interrupted sweep, previous checkpoint stage="
                                + resumedStage);
                    }
                    UIHookManager instagramUI = new UIHookManager();
                    try {
                        if (!skip("instagramUI")) instagramUI.mainActivity(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | InstagramUI): ❌ Failed to hook");
                    }

                    IGNetworkInterceptor interceptor = new IGNetworkInterceptor();

                    // --- Feature Hooks ---

                    // Developer Options
                    try {
                        if (!skip("DevOptionsUnlockHook")) new DevOptionsUnlockHook().handleDevOptions(dexKitBridge);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | DevOptions): ❌ Failed to hook");
                    }

                    sweepGroupDone("dev");
                    // Direct media library and offline mirror (only on builds IgNames knows)
                    try {
                        if (!skip("DirectLibraryHook")) ps.reso.instaeclipse.library.android.DirectLibraryHook.install(context, hostClassLoader, dexKitBridge);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | MediaLibrary): ❌ Failed to hook: " + t);
                    }

                    // Ghost Mode
                    try {
                        if (!skip("GhostDMSeenHook")) new GhostDMSeenHook().handleSeenBlock(dexKitBridge); // DM Seen
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | GhostSeen): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("LocalReadKeeper")) ps.reso.instaeclipse.mods.ghost.LocalReadKeeper.install(dexKitBridge, hostClassLoader); // Read chats stay read after a refresh
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | LocalRead): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("SeenReceiptIndicator")) ps.reso.instaeclipse.mods.ghost.SeenReceiptIndicator.install(dexKitBridge, hostClassLoader); // Held / sent mark in the chat
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | SeenReceipt): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("GhostDMMarkAsReadHook")) new GhostDMMarkAsReadHook(moduleSourceDir).install(lpparam.classLoader); // Mark as Read Button
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | GhostSeen): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("GhostChannelMarkAsReadHook")) new GhostChannelMarkAsReadHook().install(lpparam.classLoader); // Channel Mark as Read Button
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | GhostSeen): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("GhostTypingIndicatorHook")) new GhostTypingIndicatorHook().handleTypingBlock(dexKitBridge); // DM Typing
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | GhostTyping): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("GhostScreenshotDetectionHook")) new GhostScreenshotDetectionHook().handleScreenshotBlock(dexKitBridge); // Screenshot
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | GhostScreenshot): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("GhostViewOnceHook")) new GhostViewOnceHook().handleViewOnceBlock(dexKitBridge); // View Once
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | GhostViewOnce): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("GhostViewOnceReplayHook")) new ps.reso.instaeclipse.mods.ghost.GhostViewOnceReplayHook().install(dexKitBridge, lpparam.classLoader); // Unlimited view-once replays
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ViewOnceReplay): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("GhostBlendVisitsHook")) new ps.reso.instaeclipse.mods.ghost.GhostBlendVisitsHook().install(dexKitBridge, lpparam.classLoader); // Hide Blend visits
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | BlendVisits): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("DirectMutationGhostHook")) new ps.reso.instaeclipse.mods.ghost.DirectMutationGhostHook().install(dexKitBridge, lpparam.classLoader); // Voice privacy + Seen after reply/reaction + Story reply seen
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | DirectMutation): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("GhostStorySeenHook")) new GhostStorySeenHook().handleStorySeenBlock(dexKitBridge); // Story Seen
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | GhostStorySeen): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("GhostStoryInteractionHook")) new ps.reso.instaeclipse.mods.ghost.GhostStoryInteractionHook().install(dexKitBridge, lpparam.classLoader); // Story seen after like
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | StoryInteraction): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("StoryTrayOrderHook")) ps.reso.instaeclipse.mods.ghost.StoryTrayOrderHook.install(dexKitBridge, lpparam.classLoader); // unseen stories first
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | StoryTrayOrder): ❌ Failed to hook");
                    }
                    // Stories: tray filter, Follow in the story header
                    try {
                        if (!skip("StoryTrayFilterHook")) new ps.reso.instaeclipse.mods.feed.StoryTrayFilterHook().install(dexKitBridge, lpparam.classLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StoryTrayFilter): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("StoryFollowButtonHook")) new ps.reso.instaeclipse.mods.ui.StoryFollowButtonHook().install(dexKitBridge, lpparam.classLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StoryFollow): ❌ Failed to hook: " + t);
                    }
                    try {
                        ps.reso.instaeclipse.utils.ghost.CurrentConversation.install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | CurrentConversation): ❌ Failed to hook");
                    }

                    try {
                        ps.reso.instaeclipse.mods.ghost.ConversationMenuHook.install();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ConversationMenu): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("KeepUnsentMessagesHook")) new KeepUnsentMessagesHook().install(dexKitBridge, lpparam.classLoader); // Keep Unsent
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | KeepUnsent): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("UnsentThreadButtonHook")) new ps.reso.instaeclipse.mods.ghost.UnsentThreadButtonHook().install(lpparam.classLoader); // per-thread unsent button
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | UnsentBtn): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("HideChatsHook")) new ps.reso.instaeclipse.mods.ghost.HideChatsHook().install(dexKitBridge, lpparam.classLoader); // Hide Specific Chats
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | HideChats): ❌ Failed to hook");
                    }

                    try {
                        if (!skip("CustomFontHook")) new ps.reso.instaeclipse.mods.ui.CustomFontHook().installLate(lpparam.classLoader); // emoji loader + fonts the system set up after attach
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | CustomFont): ❌ Failed to hook");
                    }

                    ps.reso.instaeclipse.mods.ui.RemoveMetaAIHook metaAi = new ps.reso.instaeclipse.mods.ui.RemoveMetaAIHook();
                    try {
                        if (!skip("metaAi")) metaAi.install(lpparam.classLoader);              // composer/search XML layouts
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | RemoveMetaAI): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("metaAi")) metaAi.installReels(dexKitBridge, lpparam.classLoader); // reels Litho unit (#179)
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | RemoveMetaAI): ❌ Failed to hook");
                    }

                    sweepGroupDone("ghost-metaai");
                    // Disable Repost (feed + reels) - UI/action level; network drop is ineffective
                    try {
                        if (!skip("DisableRepostHook")) new ps.reso.instaeclipse.mods.ui.DisableRepostHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | DisableRepost): ❌ Failed to hook");
                    }

                    // Hide Repost / Save on posts (Home and elsewhere): the Litho action bar
                    try {
                        if (!skip("FeedUfiButtonsHook")) new ps.reso.instaeclipse.mods.feed.FeedUfiButtonsHook().install(dexKitBridge, lpparam.classLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | FeedButtons): ❌ Failed to hook: " + t);
                    }

                    // Download buttons right on Stories (next to the like button)
                    try {
                        if (!skip("InlineDownloadButtons")) ps.reso.instaeclipse.mods.media.InlineDownloadButtons.install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | DownloadButtons): ❌ Failed to hook: " + t);
                    }

                    // Chats: message box and call buttons, active time, alerts, notes from posts
                    try {
                        if (!skip("ComposerButtonsHook")) new ps.reso.instaeclipse.mods.direct.ComposerButtonsHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Chats): ❌ Failed to hook: " + t);
                    }
                    // Swipe up can't turn vanish mode on; hide the Hidden requests row
                    try {
                        if (!skip("DisappearingSwipeHook")) new ps.reso.instaeclipse.mods.direct.DisappearingSwipeHook().install(dexKitBridge, lpparam.classLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | DisappearingSwipe): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("HideHiddenRequestsHook")) new ps.reso.instaeclipse.mods.direct.HideHiddenRequestsHook().install(dexKitBridge, lpparam.classLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | HiddenRequests): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("ActiveTimeHook")) new ps.reso.instaeclipse.mods.direct.ActiveTimeHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Chats): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("ActivityAlertsHook")) new ps.reso.instaeclipse.mods.direct.ActivityAlertsHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Chats): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("NoteReshareHook")) new ps.reso.instaeclipse.mods.direct.NoteReshareHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Chats): ❌ Failed to hook: " + t);
                    }

                    try {
                        if (!skip("LockDirectMessagesHook")) new ps.reso.instaeclipse.mods.ui.LockDirectMessagesHook().install(lpparam.classLoader); // Lock DMs (#182)
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | LockDMs): ❌ Failed to hook");
                    }

                    // Hide in-feed widget units (suggested users panels, surveys, carousels, etc.)
                    try {
                        if (!skip("HideSuggestedFeedItemsHook")) new HideSuggestedFeedItemsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | HideSuggested): ❌ Failed to hook");
                    }

                    sweepGroupDone("feed");
                    // Ads Blocker
                    try {
                        if (!skip("AdBlocker")) new AdBlocker().disableSponsoredContent(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | AdBlocker): ❌ Failed to hook");
                    }

                    // tracking link disable
                    try {
                        if (!skip("TrackingLinkDisable")) new TrackingLinkDisable().disableTrackingLinks(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | TrackingLinkDisable): ❌ Failed to hook");
                    }

                    // Exact timestamps instead of "3h ago" (#232)
                    try {
                        if (!skip("ExactTimestampHook")) new ps.reso.instaeclipse.mods.misc.ExactTimestampHook().install(dexKitBridge);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ExactTime): ❌ Failed to hook");
                    }

                    // Auto-expand feed captions (#246)
                    try {
                        if (!skip("ExpandCaptionsHook")) new ps.reso.instaeclipse.mods.feed.ExpandCaptionsHook().install(dexKitBridge);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ExpandCaptions): ❌ Failed to hook");
                    }

                    // Hide community notes (#259)
                    try {
                        if (!skip("HideCommunityNotesHook")) new ps.reso.instaeclipse.mods.feed.HideCommunityNotesHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | CommunityNotes): ❌ Failed to hook");
                    }

                    sweepGroupDone("ads-feedflags");
                    // Extras: tapping a reel mutes instead of pausing
                    try {
                        if (!skip("ReelsControlsHook")) new ps.reso.instaeclipse.mods.extras.ReelsControlsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Reels): ❌ Failed to hook: " + t);
                    }

                    // "Suggested for you" page between stories
                    try {
                        if (!skip("HideStorySuggestionsHook")) ps.reso.instaeclipse.mods.feed.HideStorySuggestionsHook.install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | HideStorySuggestions): ❌ Failed to hook: " + t);
                    }

                    // Suggested accounts and filtered reels out of the Reels tab (#298)
                    try {
                        if (!skip("HideReelsItemsHook")) new ps.reso.instaeclipse.mods.feed.HideReelsItemsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | HideReels): ❌ Failed to hook: " + t);
                    }

                    // Reels letterbox bars filled with a blurred frame
                    try {
                        if (!skip("ReelsBlurBarsHook")) new ps.reso.instaeclipse.mods.extras.ReelsBlurBarsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ReelsBlurBars): ❌ Failed to hook: " + t);
                    }

                    // Animated Reels seek bar designs
                    try {
                        if (!skip("ReelSeekBarHook")) new ps.reso.instaeclipse.mods.extras.ReelSeekBarHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ReelSeekBar): ❌ Failed to hook: " + t);
                    }

                    // Characters design on pull to refresh
                    try {
                        if (!skip("RefreshCharacterHook")) new ps.reso.instaeclipse.mods.extras.RefreshCharacterHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | RefreshCharacter): ❌ Failed to hook: " + t);
                    }

                    // Characters design on the story progress bar
                    try {
                        if (!skip("StoryBarHook")) new ps.reso.instaeclipse.mods.extras.StoryBarHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StoryBar): ❌ Failed to hook: " + t);
                    }

                    // Characters design on unseen story rings
                    try {
                        if (!skip("StoryRingHook")) new ps.reso.instaeclipse.mods.extras.StoryRingHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StoryRing): ❌ Failed to hook: " + t);
                    }

                    // Characters design on the voice recording wave
                    try {
                        if (!skip("VoiceWaveHook")) new ps.reso.instaeclipse.mods.extras.VoiceWaveHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | VoiceWave): ❌ Failed to hook: " + t);
                    }

                    // Characters design on the DM typing bubble (only what we see)
                    try {
                        if (!skip("TypingDotsHook")) new ps.reso.instaeclipse.mods.extras.TypingDotsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | TypingDots): ❌ Failed to hook: " + t);
                    }

                    // Rounded corners on reels
                    try {
                        if (!skip("RoundedReelsHook")) new ps.reso.instaeclipse.mods.extras.RoundedReelsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | RoundedReels): ❌ Failed to hook: " + t);
                    }

                    // Clean up the reel overlay (#279)
                    try {
                        if (!skip("ReelsCleanupHook")) new ps.reso.instaeclipse.mods.extras.ReelsCleanupHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ReelsCleanup): ❌ Failed to hook: " + t);
                    }
                    // Reels: hide the author's Follow, resume a reel where you left it
                    try {
                        if (!skip("ReelsFollowButtonHook")) new ps.reso.instaeclipse.mods.ui.ReelsFollowButtonHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ReelsFollow): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("ResumeReelsHook")) new ps.reso.instaeclipse.mods.media.ResumeReelsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ResumeReels): ❌ Failed to hook: " + t);
                    }

                    // Extras: lift the 5-account limit
                    try {
                        if (!skip("AccountLimitHook")) new ps.reso.instaeclipse.mods.extras.AccountLimitHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | UnlimitedAccounts): ❌ Failed to hook: " + t);
                    }

                    // Extras: keep Instagram's realtime connection down (appear offline)
                    try {
                        if (!skip("AirplaneModeHook")) new ps.reso.instaeclipse.mods.extras.AirplaneModeHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Airplane): ❌ Failed to hook: " + t);
                    }

                    // Extras: pick the largest image candidate
                    try {
                        if (!skip("HighResolutionImageHook")) new ps.reso.instaeclipse.mods.extras.HighResolutionImageHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | HighResImages): ❌ Failed to hook: " + t);
                    }

                    // Extras: skip contact/location onboarding pages
                    try {
                        if (!skip("OnboardingPromptHook")) new ps.reso.instaeclipse.mods.extras.OnboardingPromptHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | Onboarding): ❌ Failed to hook: " + t);
                    }

                    // Extras: add FLAG_IMMUTABLE to IG's legacy push registration intent
                    try {
                        if (!skip("NotificationRegistrationHook")) new ps.reso.instaeclipse.mods.extras.NotificationRegistrationHook().install();
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | NotificationFix): ❌ Failed to hook: " + t);
                    }

                    // Opt-in observer first, so it sees Instagram's original notify/cancel calls
                    // before the optional grouping hook can transform or suppress a notification.
                    try {
                        if (!skip("NotificationReplayTraceHook")) new ps.reso.instaeclipse.mods.extras.NotificationReplayTraceHook().installIfAsked();
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | NotifTrace): ❌ Failed to hook: " + t);
                    }

                    // Group or mute Instagram's notifications
                    try {
                        if (!skip("NotificationControlHook")) new ps.reso.instaeclipse.mods.extras.NotificationControlHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | NotificationControl): ❌ Failed to hook: " + t);
                    }

                    // Startup tab
                    try {
                        if (!skip("StartupTabHook")) new ps.reso.instaeclipse.mods.ui.StartupTabHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StartupTab): ❌ Failed to hook: " + t);
                    }

                    // Back on the home feed leaves Instagram (#272)
                    try {
                        if (!skip("BackLeavesHomeHook")) new ps.reso.instaeclipse.mods.ui.BackLeavesHomeHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | BackLeavesHome): ❌ Failed to hook: " + t);
                    }

                    // Extras: no swipe to camera from the feed
                    try {
                        if (!skip("SwipeToCameraHook")) new ps.reso.instaeclipse.mods.extras.SwipeToCameraHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | SwipeCamera): ❌ Failed to hook: " + t);
                    }

                    // home feed shows only accounts you follow
                    try {
                        if (!skip("FollowingOnlyFeedHook")) new ps.reso.instaeclipse.mods.feed.FollowingOnlyFeedHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | FollowingOnlyFeed): ❌ Failed to hook");
                    }

                    // Links from other apps: a re-signed Instagram must trust itself to hand them on
                    try {
                        if (!skip("SelfTrustHook")) ps.reso.instaeclipse.mods.core.SelfTrustHook.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | SelfTrust): ❌ Failed to hook: " + t);
                    }

                    // Home opens on Instagram's Following feed
                    try {
                        if (!skip("FollowingHomeHook")) new ps.reso.instaeclipse.mods.feed.FollowingHomeHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | FollowingHome): ❌ Failed to hook: " + t);
                    }

                    // Full screen Home: system bars hidden while Home is in front
                    try {
                        if (!skip("FullScreenHomeHook")) new ps.reso.instaeclipse.mods.ui.FullScreenHomeHook().install();
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | FullScreenHome): ❌ Failed to hook: " + t);
                    }

                    // Double-tap like animation picked from Instagram's own set
                    try {
                        if (!skip("LikeAnimationHook")) new ps.reso.instaeclipse.mods.feed.LikeAnimationHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | LikeAnimation): ❌ Failed to hook: " + t);
                    }

                    // "Follows you" label on profiles (#239)
                    try {
                        if (!skip("ProfileFollowsYouHook")) new ps.reso.instaeclipse.mods.ui.ProfileFollowsYouHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | FollowsYou): ❌ Failed to hook");
                    }

                    // Playback speed for feed videos + forced reel seek bar (#247)
                    try {
                        if (!skip("PlaybackSpeedHook")) new ps.reso.instaeclipse.mods.media.PlaybackSpeedHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | PlaybackSpeed): ❌ Failed to hook");
                    }

                    // Keep the open video playing when you leave Instagram
                    try {
                        if (!skip("BackgroundPlayHook")) new ps.reso.instaeclipse.mods.media.BackgroundPlayHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | BackgroundPlay): ❌ Failed to hook: " + t);
                    }

                    // Reels Picture-in-Picture: Instagram's own floating reel window
                    try {
                        if (!skip("VideoPipHook")) new ps.reso.instaeclipse.mods.media.VideoPipHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | VideoPiP): ❌ Failed to hook: " + t);
                    }

                    // In-feed video controls: seek bar, hold for 2x, double-tap to skip. After PlaybackSpeedHook (player tracking)
                    try {
                        if (!skip("FeedVideoControlsHook")) new ps.reso.instaeclipse.mods.extras.FeedVideoControlsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | FeedVideo): ❌ Failed to hook: " + t);
                    }

                    // Hide the DM Notes tray (#241)
                    try {
                        if (!skip("HideNotesTrayHook")) new ps.reso.instaeclipse.mods.ui.HideNotesTrayHook().install(dexKitBridge);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | NotesTray): ❌ Failed to hook");
                    }

                    // Even spacing between the inbox header, search, notes and list
                    try {
                        if (!skip("InboxSpacingHook")) new ps.reso.instaeclipse.mods.ui.InboxSpacingHook().install(dexKitBridge);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | InboxSpacing): ❌ Failed to hook: " + t);
                    }

                    // Keep the Notes tray in Instagram's own colors under a custom theme
                    try {
                        if (!skip("NotesThemeGuard")) ps.reso.instaeclipse.mods.ui.theme.NotesThemeGuard.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {}

                    // Download DM voice messages (#223)
                    try {
                        if (!skip("VoiceMessageDownloadHook")) new ps.reso.instaeclipse.mods.media.VoiceMessageDownloadHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | VoiceDL) ❌ Failed to hook");
                    }

                    // Keep DM edit history (#243)
                    try {
                        if (!skip("EditHistoryHook")) new ps.reso.instaeclipse.mods.ghost.EditHistoryHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | EditHistory) ❌ Failed to hook");
                    }

                    // Jump to the first message of a DM (#244)
                    try {
                        if (!skip("JumpToFirstMessageHook")) new ps.reso.instaeclipse.mods.ghost.JumpToFirstMessageHook().install();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | JumpFirst) ❌ Failed to hook");
                    }
                    try {
                        if (!skip("ReadReceiptChatHook")) new ps.reso.instaeclipse.mods.ghost.ReadReceiptChatHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ReadReceiptChat) ❌ Failed to hook: " + t);
                    }

                    // Per-chat call block in the chat menu
                    try {
                        if (!skip("CallBlockChatHook")) new ps.reso.instaeclipse.mods.ghost.CallBlockChatHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | CallBlockChat): ❌ Failed to hook: " + t);
                    }

                    // Observe untouched Instagram rows before the search/sort hook changes them.
                    try {
                        if (!skip("StoryViewerDiagnosticsHook")) new ps.reso.instaeclipse.mods.ui.StoryViewerDiagnosticsHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ViewerDiag) ❌ Failed to hook");
                    }

                    // Search and sort the already-loaded story viewers (Plus-style).
                    try {
                        if (!skip("StoryViewerSearchHook")) new ps.reso.instaeclipse.mods.ui.StoryViewerSearchHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ViewerSearch) ❌ Failed to hook");
                    }

                    // Search inside the comments sheet (#230)
                    try {
                        if (!skip("CommentSearchHook")) new ps.reso.instaeclipse.mods.misc.CommentSearchHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | CommentSearch) ❌ Failed to hook");
                    }

                    // Export a DM chat to HTML (#225)
                    try {
                        if (!skip("ChatExportHook")) new ps.reso.instaeclipse.mods.ghost.ChatExportHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ChatExport) ❌ Failed to hook");
                    }

                    // Voice messages list on the chat details page (#307). After ChatExportHook (message store)
                    try {
                        if (!skip("VoiceMessagesHook")) new ps.reso.instaeclipse.mods.ghost.VoiceMessagesHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | VoiceList): ❌ Failed to hook: " + t);
                    }

                    // Export followers / following to CSV (#224)
                    try {
                        if (!skip("FollowListExportHook")) new ps.reso.instaeclipse.mods.misc.FollowListExportHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | FollowExport) ❌ Failed to hook");
                    }

                    // Like undo window (#235) - after HideSuggestedFeedItemsHook (has_liked getter)
                    try {
                        if (!skip("LikeUndoHook")) new ps.reso.instaeclipse.mods.misc.LikeUndoHook().install(dexKitBridge);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | LikeUndo): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("FollowConfirmHook")) new ps.reso.instaeclipse.mods.misc.FollowConfirmHook().install(dexKitBridge);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | FollowConfirm): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("ProfileMenuHook")) new ps.reso.instaeclipse.mods.ui.ProfileMenuHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ProfileMenu) ❌ Failed to hook");
                    }
                    try {
                        if (!skip("PostCountSpoof")) ps.reso.instaeclipse.mods.feed.PostCountSpoof.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ProfileMenu) ❌ Failed to hook");
                    }
                    try {
                        if (!skip("ProfileSpoofHook")) new ps.reso.instaeclipse.mods.ui.ProfileSpoofHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ProfileSpoof) ❌ Failed to hook");
                    }
                    try {
                        if (!skip("OwnAnalyzer")) ps.reso.instaeclipse.mods.misc.OwnAnalyzer.install();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | OwnAnalyzer) ❌ Failed to start");
                    }
                    try {
                        if (!skip("HistoryCapture")) ps.reso.instaeclipse.mods.media.HistoryCapture.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | History) ❌ Failed to start: " + t);
                    }

                    // Hide "Create group" on the DM share sheet (#240)
                    try {
                        if (!skip("ShareSheetCleanupHook")) new ps.reso.instaeclipse.mods.ui.ShareSheetCleanupHook().install(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ShareSheet): ❌ Failed to hook");
                    }

                    // Open links in the external browser (#229)
                    try {
                        if (!skip("ExternalBrowserHook")) new ps.reso.instaeclipse.mods.misc.ExternalBrowserHook().install();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ExternalBrowser): ❌ Failed to hook");
                    }

                    sweepGroupDone("extras-dm");
                    // Miscellaneous
                    try {
                        if (!skip("DisableStoryFlippingHook")) new DisableStoryFlippingHook().handleStoryFlippingDisable(dexKitBridge); // Story Flipping
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | StoryFlipping): ❌ Failed to hook");
                    }

                    // Story Mentions
                    try {
                        if (!skip("StoryMentionHook")) new StoryMentionHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | StoryMentions): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("StoryLinksHook")) new ps.reso.instaeclipse.mods.misc.StoryLinksHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StoryLinks): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("StoryInfoHook")) new ps.reso.instaeclipse.mods.misc.StoryInfoHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StoryInfo): ❌ Failed to hook: " + t);
                    }

                    // Comment Copy
                    try {
                        if (!skip("CommentCopyHook")) new CommentCopyHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | CopyComment): ❌ Failed to hook");
                    }

                    // Caption Copy
                    try {
                        if (!skip("CaptionCopyContextMenuHook")) new CaptionCopyContextMenuHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | Caption): ❌ Failed to hook");
                    }

                    // Open comments without the keyboard (Android framework methods only)
                    try {
                        if (!skip("CommentNoKeyboardHook")) new ps.reso.instaeclipse.mods.extras.CommentNoKeyboardHook().install();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | CommentNoKeyboard): ❌ Failed to hook");
                    }

                    // Disable Double Tap to Like
                    try {
                        if (!skip("DisableDoubleTapLikeHook")) new DisableDoubleTapLikeHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | DoubleTapLike): ❌ Failed to hook");
                    }
                    // ...and in comments and DMs
                    try {
                        if (!skip("DoubleTapExtrasHook")) new ps.reso.instaeclipse.mods.misc.DoubleTapExtrasHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | DoubleTapLike): ❌ comments/DMs: " + t);
                    }

                    // Feed gestures: pull to refresh, tab swipes, pinch zoom, hold to preview, Home re-tap
                    try {
                        if (!skip("FeedGesturesHook")) new ps.reso.instaeclipse.mods.extras.FeedGesturesHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | FeedGestures): ❌ Failed to hook: " + t);
                    }

                    // Photo Zoom (long-press)
                    try {
                        if (!skip("FeedPhotoZoomHook")) new FeedPhotoZoomHook().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | PhotoZoom): ❌ Failed to hook");
                    }

                    // Location Spoof
                    try {
                        if (!skip("LocationSpoofHook")) new LocationSpoofHook().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | SpoofLocation): ❌ Failed to hook");
                    }

                    // Custom Theme
                    try {
                        if (!skip("IgThemeHook")) new IgThemeHook().install(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | Theme): ❌ Failed to hook");
                    }

                    // Force Reel Quality
                    try {
                        if (!skip("ForceReelQualityHook")) new ForceReelQualityHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ForceReelQuality): ❌ Failed to hook");
                    }

                    // Normal brightness for HDR (Android's own window API)
                    try {
                        if (!skip("HdrBrightnessHook")) new ps.reso.instaeclipse.mods.media.HdrBrightnessHook().install();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | HdrBrightness): ❌ Failed to hook");
                    }

                    // Force "Upload at highest quality" always on
                    try {
                        if (!skip("MaxUploadQualityHook")) new ps.reso.instaeclipse.mods.media.MaxUploadQualityHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | MaxUploadQuality) ❌ Failed to hook");
                    }

                    try {
                        if (!skip("DisableVideoAutoPlayHook")) new DisableVideoAutoPlayHook().handleAutoPlayDisable(dexKitBridge); // Video Autoplay
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | AutoPlayDisable): ❌ Failed to hook");
                    }

                    // Build Expired Popup
                    try {
                        if (!skip("BuildExpiredPopupHook")) new BuildExpiredPopupHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | BuildExpired): ❌ Failed to hook");
                    }

                    // Media Download (feed)
                    try {
                        if (!skip("FeedVideoDownloadHook")) new FeedVideoDownloadHook().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | MediaDownload): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("FeedVideoDownloadHook")) FeedVideoDownloadHook.installVideoUrlCaptureHook(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | MediaDownload): ❌ Failed to hook");
                    }

                    // Media info getters (#231): pre-resolve on this background sweep
                    // thread so the tap-time lazy lookup finds a warm cache. Gated on
                    // offerMediaInfo inside (flag off = no scan, fail-fast).
                    try {
                        if (!skip("MediaInfo")) ps.reso.instaeclipse.mods.media.MediaInfo.preResolveGetters();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | MediaInfo): ❌ Failed to pre-resolve");
                    }

                    // Post Download - three-dots menu (replaces floating button + long-press)
                    try {
                        if (!skip("PostDownloadContextMenuHook")) new PostDownloadContextMenuHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | PostDownload): ❌ Failed to hook");
                    }

                    // Save Instants (#184) - long-press a received Instant (quicksnap) to save it
                    try {
                        if (!skip("InstantSaveHook")) new ps.reso.instaeclipse.mods.media.InstantSaveHook().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | InstantSave): ❌ Failed to hook");
                    }

                    // Upload Instants from gallery (#199) - swap gallery bitmap into quicksnap send
                    try {
                        if (!skip("InstantUploadHook")) new ps.reso.instaeclipse.mods.media.InstantUploadHook().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | InstantUpload): ❌ Failed to hook");
                    }

                    // Instants viewer (swipe, zoom, save button, screenshots) and preview before sending
                    try {
                        if (!skip("InstantViewerHook")) new ps.reso.instaeclipse.mods.media.InstantViewerHook().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | InstantViewer): ❌ Failed to hook");
                    }
                    try {
                        if (!skip("InstantPreviewHook")) new ps.reso.instaeclipse.mods.media.InstantPreviewHook().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | InstantPreview): ❌ Failed to hook");
                    }

                    // Keep Ephemeral Messages
                    try {
                        if (!skip("GhostEphemeralKeepHook")) new GhostEphemeralKeepHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | EphemeralHook): ❌ Failed to hook");
                    }

                    // Permanent View Mode (view-once / view-twice → permanent)
                    try {
                        if (!skip("GhostPermanentViewHook")) new GhostPermanentViewHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ViewOnceMedia): ❌ Failed to hook");
                    }

                    // The once/twice corner icon is not restored any more: on IG 459 the value it
                    // writes back also makes Instagram draw the photo blurred again.
                    try {
                        if (false && !skip("ViewOnceBadgeHook")) new ViewOnceBadgeHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | VOBadge): ❌ Failed to hook");
                    }

                    // Locked saved collections (#219)
                    try {
                        if (!skip("LockedCollectionsHook")) new ps.reso.instaeclipse.mods.ui.LockedCollectionsHook().install(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | LockedColl) ❌ Failed to hook");
                    }

                    // Saved button on your own profile (#237)
                    try {
                        if (!skip("SavedOnProfileHook")) new ps.reso.instaeclipse.mods.ui.SavedOnProfileHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | SavedProfile) ❌ Failed to hook");
                    }
                    try {
                        if (!skip("HideHeaderButtonsHook")) new ps.reso.instaeclipse.mods.ui.HideHeaderButtonsHook().install(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | SavedProfile) ❌ Failed to hook");
                    }

                    // Profile header: highlights row and app banners off
                    try {
                        if (!skip("ProfileDeclutterHook")) new ps.reso.instaeclipse.mods.ui.ProfileDeclutterHook().install(dexKitBridge, hostClassLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ProfileDeclutter): ❌ Failed to hook: " + t);
                    }
                    // Profile: bio links off, long-press the username to copy it
                    try {
                        if (!skip("ProfileBioLinksHook")) new ps.reso.instaeclipse.mods.profile.ProfileBioLinksHook().install(dexKitBridge, hostClassLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ProfileBioLinks): ❌ Failed to hook: " + t);
                    }
                    try {
                        if (!skip("CopyProfileUsernameHook")) new ps.reso.instaeclipse.mods.profile.CopyProfileUsernameHook().install(dexKitBridge, hostClassLoader, context);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | CopyUsername): ❌ Failed to hook: " + t);
                    }

                    // Feed post header declutter
                    try {
                        if (!skip("FeedDeclutterHook")) new ps.reso.instaeclipse.mods.ui.FeedDeclutterHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | FeedDeclutter): ❌ Failed to hook: " + t);
                    }

                    // Instagram's own app icons, picked by long-pressing the logo
                    try {
                        if (!skip("AppIconPickerHook")) new ps.reso.instaeclipse.mods.ui.AppIconPickerHook().install(hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | AppIcons): ❌ Failed to hook: " + t);
                    }

                    // Glass navigation bar (#281)
                    try {
                        if (!skip("GlassTabBarHook")) new ps.reso.instaeclipse.mods.ui.GlassTabBarHook().install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | GlassTabBar): ❌ Failed to hook: " + t);
                    }

                    // Download a post/reel link shared to InstaEclipse from another app (#236)
                    try {
                        if (!skip("ShareLinkDownloadHook")) new ps.reso.instaeclipse.mods.media.ShareLinkDownloadHook().install(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ShareDL) ❌ Failed to hook");
                    }

                    // Ask before calling (#277)
                    try {
                        if (!skip("CallConfirmHook")) ps.reso.instaeclipse.mods.ghost.CallConfirmHook.install();
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | CallConfirm): ❌ Failed to hook");
                    }

                    // Incoming call blocker
                    try {
                        if (!skip("CallBlockerHook")) ps.reso.instaeclipse.mods.ghost.CallBlockerHook.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | CallBlocker): ❌ Failed to hook: " + t);
                    }

                    // Don't save searches (#280)
                    try {
                        if (!skip("SearchHistoryHook")) ps.reso.instaeclipse.mods.ghost.SearchHistoryHook.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | SearchHistory): ❌ Failed to hook");
                    }

                    // Ask before refreshing the feed (#278)
                    try {
                        if (!skip("FeedRefreshConfirmHook")) ps.reso.instaeclipse.mods.feed.FeedRefreshConfirmHook.install(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | RefreshConfirm): ❌ Failed to hook");
                    }

                    // Rounded feed post corners (#276)
                    try {
                        if (!skip("RoundedFeedPostsHook")) ps.reso.instaeclipse.mods.feed.RoundedFeedPostsHook.install(hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | RoundedPosts): ❌ Failed to hook");
                    }

                    // Story tray size and ring color (#283)
                    try {
                        if (!skip("StoryTrayHook")) ps.reso.instaeclipse.mods.ui.StoryTrayHook.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | StoryTray): ❌ Failed to hook");
                    }

                    // The story tray stays at the top of the feed, never over the posts
                    try {
                        if (!skip("MidFeedStoryTrayHook")) ps.reso.instaeclipse.mods.ui.MidFeedStoryTrayHook.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | MidFeedTray): ❌ Failed to hook: " + t);
                    }

                    // Characters design on the DM chats list's story rings (Compose borders)
                    try {
                        if (!skip("StoryRingHook")) ps.reso.instaeclipse.mods.extras.StoryRingHook.installBorder(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StoryRing): ❌ Failed to hook border rings: " + t);
                    }

                    // Story Download
                    try {
                        if (!skip("StoryDownloadHook")) new StoryDownloadHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | StoryDownload): ❌ Failed to hook");
                    }

                    // Reel Download
                    try {
                        if (!skip("ReelDownloadHook")) new ReelDownloadHook().install(dexKitBridge, lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ReelDownload): ❌ Failed to hook");
                    }

                    // Profile Picture Download
                    try {
                        if (!skip("ProfilePicDownloadHook")) ProfilePicDownloadHook.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ProfileDownload): ❌ Failed to hook");
                    }

                    // Network Interceptor (InstaEclipse interceptor expects the compat param type)
                    try {
                        if (!skip("interceptor")) interceptor.handleInterceptor(toCompatParam(lpparam));
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | Interceptor): ❌ Failed to hook");
                    }

                    // Fewer background wake-ups (battery): Instagram's heartbeat / upload alarms and its prefetch job
                    try {
                        if (!skip("StopWakeupsHook")) new ps.reso.instaeclipse.mods.battery.StopWakeupsHook().install();
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | StopWakeups): ❌ Failed to hook: " + t);
                    }

                    // Explore: ask for the non-personalized grid
                    try {
                        if (!skip("ExploreNoPersonalizationHook")) ps.reso.instaeclipse.mods.network.ExploreNoPersonalizationHook.install(dexKitBridge, hostClassLoader);
                    } catch (Throwable t) {
                        ModuleLog.error("(InstaEclipse | ExploreNoPersonalization): ❌ Failed to hook: " + t);
                    }

                    // Crash guard: drop tasks rejected by already-shut-down executors (carousel/
                    // realtime teardown race on IG 446+/447.0.0.39+) instead of letting AbortPolicy
                    // throw and hard-crash the app.
                    try {
                        if (!skip("TerminatedExecutorGuard")) new ps.reso.instaeclipse.mods.core.TerminatedExecutorGuard().install(lpparam.classLoader);
                    } catch (Throwable ignored) {
                        ModuleLog.error("(InstaEclipse | ExecGuard): ❌ Failed to hook");
                    }

                    sweepGroupDone("misc-media");
                    // Every lookup is cached now: later launches install inline.
                    DexKitCache.saveString(CACHE_COMPLETE_KEY, CACHE_COMPLETE_VALUE);
                    // apply() is asynchronous; flush before the process can be killed so the
                    // warm path is not lost after a completed sweep.
                    DexKitCache.flush();
                    // One-off seed generation: adb shell setprop debug.instaeclipse.exportcache 1
                    // before launch, then pull files/instaeclipse_dexkit_seed.json from the host's
                    // external files dir. Never runs unless the property is set.
                    if ("1".equals(debugProp("debug.instaeclipse.exportcache"))) {
                        try {
                            File dir = context.getExternalFilesDir(null);
                            if (dir != null) DexKitCache.exportTo(new File(dir, "instaeclipse_dexkit_seed.json"));
                            String json = DexKitCache.exportJson();
                            if (json != null) {
                                for (int i = 0; i < json.length(); i += 1500) {
                                    ModuleLog.line("(DexKitCache) seedchunk " + i + " "
                                            + json.substring(i, Math.min(json.length(), i + 1500)));
                                }
                                ModuleLog.line("(DexKitCache) seedchunkend " + json.length());
                            }
                        } catch (Throwable th) {
                            ModuleLog.error("(DexKitCache) seed export trigger failed: " + th);
                        }
                    }
                    };

                    // The whole sweep -- DexKit load/create plus every feature install --
                    // runs on one background thread, warm cache or cold. It used to run
                    // inline on this (main) thread when the cache was warm, which blocked
                    // Application.attach for the full install list at every launch; the
                    // cold path already proved background installation safe, and the
                    // attach-time lifecycle hooks above keep the menu entry available
                    // while the sweep runs. Guarded once per process, and covered by the
                    // startup guard's persisted marker for the whole segment.
                    if (!featureSweepStarted.compareAndSet(false, true)) {
                        ModuleLog.line("(InstaEclipse): feature sweep already started in this process, skipping duplicate");
                        return;
                    }
                    boolean warm = DexKitCache.isCacheValid()
                            && CACHE_COMPLETE_VALUE.equals(DexKitCache.loadString(CACHE_COMPLETE_KEY));
                    ModuleLog.line("(InstaEclipse): installing hooks in background"
                            + (warm ? " (warm cache)" : " (first launch for this Instagram version or module build)"));
                    Thread t = new Thread(() -> {
                        long start = android.os.SystemClock.elapsedRealtime();
                        // Guard first, on this background thread: resolving a leftover
                        // marker may call ApplicationExitInfo, which must not block
                        // attach on the main thread either.
                        ps.reso.instaeclipse.utils.crash.StartupGuard.init(
                                context, startupBuildKey(context));
                        if (ps.reso.instaeclipse.utils.crash.StartupGuard.isSegmentSkipped(DEXKIT_SEGMENT)) {
                            // Core-only: early lifecycle + menu hooks are already installed
                            // from attach; the DexKit sweep stays off until Instagram or
                            // the module build changes (which resets the guard).
                            ModuleLog.line("(InstaEclipse): startup guard "
                                    + ps.reso.instaeclipse.utils.crash.StartupGuard.skipReason(DEXKIT_SEGMENT)
                                    + " for " + DEXKIT_SEGMENT + ": core-only, skipping DexKit sweep");
                            return;
                        }
                        ps.reso.instaeclipse.utils.crash.StartupGuard.beginSegment(DEXKIT_SEGMENT);
                        try {
                            boolean searched = initDexKitBridge();
                            installFeatureHooks.run();
                            // Only now can "not found" mean "this Instagram version doesn't have it".
                            if (searched && !dexKitMissesSplits) {
                                ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.setInstallFinished();
                                ModuleLog.line("(InstaEclipse): not in this Instagram version: "
                                        + ps.reso.instaeclipse.utils.feature.FeatureSupport.unsupported());
                                ps.reso.instaeclipse.utils.core.CompanionSync.pushAsync(context);
                            }
                        } catch (Throwable th) {
                            // An uncaught throw on this thread is a FATAL
                            // crash of the host process - log and stop here.
                            ModuleLog.error("(InstaEclipse): ❌ background hook installation failed: " + th);
                        } finally {
                            // The bridge is deliberately NOT closed here: its lifetime
                            // is the process's (process exit is the close point) because
                            // guarded runtime lazy lookups resolve through
                            // Module.dexKitBridge after the sweep - MediaInfo's Media
                            // getters and ViewPager2Input's user-input field. Both are
                            // LazyScanGuard-gated: a main-thread cache miss kicks a
                            // background resolve and returns null for that tap instead
                            // of scanning inline. (The network interceptor and custom
                            // font are NOT lazy: both install during this sweep, above,
                            // on this background thread.)
                            ps.reso.instaeclipse.utils.crash.StartupGuard.endSegment(DEXKIT_SEGMENT);
                        }
                        ModuleLog.line("(InstaEclipse): background hook installation took "
                                + (android.os.SystemClock.elapsedRealtime() - start) + " ms");
                    }, "InstaEclipse-Init");
                    t.setPriority(Thread.NORM_PRIORITY - 1);
                    t.start();
                }

            });

        } catch (Exception e) {
            ModuleLog.error("(InstaEclipse): Failed to hook " + lpparam.packageName + ": " + e.getMessage());
        }
    }

    /** First line of every Instagram session, so a shared log always says which build wrote it. */
    private static void logSessionBanner(Context context) {
        String ig = "?";
        try {
            android.content.pm.PackageInfo pi = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            ig = pi.versionName + " (" + pi.getLongVersionCode() + ")";
        } catch (Throwable ignored) {
        }
        ModuleLog.line("(InstaEclipse) session start: module "
                + ps.reso.instaeclipse.ota.OtaVersion.running(context) + " ("
                + ps.reso.instaeclipse.BuildConfig.VERSION_CODE + "), "
                + context.getPackageName() + " " + ig
                + ", tested with " + ps.reso.instaeclipse.utils.core.ExportBrand.TARGET_INSTAGRAM
                + " build=" + ps.reso.instaeclipse.BuildConfig.GIT_SHA);
    }

    /** Bridge the dual-backend load param to the compat type the interceptor expects. */
    private static ps.reso.instaeclipse.compat.callbacks.XC_LoadPackage.LoadPackageParam toCompatParam(
            ps.reso.instaeclipse.xposedcompat.XC_LoadPackage.LoadPackageParam lp) {
        ps.reso.instaeclipse.compat.callbacks.XC_LoadPackage.LoadPackageParam out =
                new ps.reso.instaeclipse.compat.callbacks.XC_LoadPackage.LoadPackageParam();
        out.packageName = lp.packageName;
        out.processName = lp.processName;
        out.classLoader = lp.classLoader;
        out.appInfo = lp.appInfo;
        out.isFirstApplication = lp.isFirstApplication;
        return out;
    }

    /** Companion-requested diagnostics report (the same receiver action). */
    private static String diagnosticReport(Context context) {
        java.util.Map<String, ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.HealthState> health =
                ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.getHealthStatus();
        int runtime = 0, installed = 0, pending = 0, failed = 0;
        StringBuilder out = new StringBuilder();
        out.append("InstaEclipse Instagram-side patch diagnostics\n")
                .append("package: ").append(context.getPackageName()).append('\n')
                .append("module: ").append(ps.reso.instaeclipse.ota.OtaVersion.running(context))
                .append(" (").append(ps.reso.instaeclipse.BuildConfig.VERSION_CODE).append(")\n")
                .append("tested with: Instagram ").append(ps.reso.instaeclipse.utils.core.ExportBrand.TARGET_INSTAGRAM).append("\n\n")
                .append("FEATURE HEALTH (enabled features)\n");
        for (java.util.Map.Entry<String, ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.HealthState> e : health.entrySet()) {
            ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.HealthState state = e.getValue();
            if (state == ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.HealthState.RUNTIME_OBSERVED) runtime++;
            else if (state == ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.HealthState.INSTALLED) installed++;
            else if (state == ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.HealthState.FAILED) failed++;
            else pending++;
            out.append(state).append(" | ")
                    .append(ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.getLabel(context, e.getKey()));
            if (state == ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.HealthState.FAILED) {
                out.append(" | ").append(ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.getFailureReason(e.getKey()));
            }
            out.append('\n');
        }
        out.append("summary: runtime=").append(runtime).append(", installed=").append(installed)
                .append(", not_exercised=").append(pending).append(", failed=").append(failed)
                .append("\n\nNOT IN THIS INSTAGRAM VERSION\n")
                .append(ps.reso.instaeclipse.utils.feature.FeatureStatusTracker.isInstallFinished()
                        ? String.join(", ", ps.reso.instaeclipse.utils.feature.FeatureSupport.unsupported())
                        : ps.reso.instaeclipse.utils.core.DiagnosticsMemory.STILL_INSTALLING)
                .append("\n\nHOOK INSTALL ATTEMPTS\n")
                .append(ps.reso.instaeclipse.utils.feature.DiagnosticTracker.format());
        out.append("\nSTARTUP GUARD\n");
        java.util.List<String> guardState =
                ps.reso.instaeclipse.utils.crash.StartupGuard.describe();
        if (guardState.isEmpty()) out.append("(no quarantine, safe mode off)\n");
        for (String line : guardState) out.append(line).append('\n');
        out.append("\nDOWNLOAD BUTTONS\n").append(ps.reso.instaeclipse.mods.media.PostReelDownloadButtons.status()).append('\n')
                .append("mid-feed story tray blocked: ").append(ps.reso.instaeclipse.mods.ui.MidFeedStoryTrayHook.status()).append('\n')
                .append("full-screen stories: ").append(ps.reso.instaeclipse.mods.media.FullScreenStoryHook.status()).append('\n');
        out.append("\nGLASS SURFACES\n").append(ps.reso.instaeclipse.mods.ui.GlassReport.format());
        out.append("\nOFFLINE HISTORY\n").append(ps.reso.instaeclipse.library.android.DirectNativeHistory.status()).append('\n');
        out.append("\nInterpretation: PASS means the install call returned normally. Runtime observed means a real Instagram code path reported success. This report does not claim UI behavior was manually exercised.\n");
        return out.toString();
    }

    private static volatile boolean legacySignalHooked;

    /**
     * Legacy-framework signal (C-18): registers the prefs-ping responder only -
     * no feature hooks, no sync receiver. The responder answers
     * ACTION_REQUEST_PREFS on the same nonce-echoed Binder reply channel as the
     * modern path, carrying framework=legacy-unsupported and no preferences.
     * Best effort: every failure is swallowed so the B3 skip-all gate holds.
     */
    private void registerLegacyFrameworkSignal() {
        if (legacySignalHooked) return;
        legacySignalHooked = true;
        try {
            // attach() is protected: getMethod would miss it (the modern path finds
            // it the same way, via findAndHookMethod's declared-method walk).
            java.lang.reflect.Method attach = android.app.Application.class.getDeclaredMethod("attach", Context.class);
            // Dual backend only: the compat bridge is unattached on a legacy
            // framework (B3 spike), xposedcompat is the backend LegacyEntry set.
            ps.reso.instaeclipse.xposedcompat.XposedBridge.hookMethod(attach, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Context context = (Context) param.args[0];
                        ps.reso.instaeclipse.utils.ipc.CompanionReceiver receiver = new ps.reso.instaeclipse.utils.ipc.CompanionReceiver() {
                            @Override
                            protected void onCommand(Context ctx, Intent intent) {
                                try {
                                    if (intent == null
                                            || !"ps.reso.instaeclipse.ACTION_REQUEST_PREFS".equals(intent.getAction())) return;
                                    Intent reply = new Intent("ps.reso.instaeclipse.ACTION_SEND_PREFS");
                                    reply.setPackage(ps.reso.instaeclipse.utils.core.CommonUtils.MY_PACKAGE_NAME);
                                    reply.putExtra(ps.reso.instaeclipse.utils.core.CommonUtils.EXTRA_FRAMEWORK,
                                            ps.reso.instaeclipse.utils.core.CommonUtils.FRAMEWORK_LEGACY_UNSUPPORTED);
                                    ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                                    ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());
                                } catch (Throwable ignored) {
                                }
                            }
                        };
                        IntentFilter filter = new IntentFilter();
                        filter.addAction("ps.reso.instaeclipse.ACTION_REQUEST_PREFS");
                        ps.reso.instaeclipse.utils.core.IpcSecurity.registerCompanionOnlyReceiver(context, receiver, filter);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * Injects a dynamic receiver into Instagram to listen for settings changes
     * sent from the InstaEclipse companion app (FeaturesFragment staging system).
     */
    private void registerSyncReceiver(Context context) {
        ps.reso.instaeclipse.utils.ipc.CompanionReceiver receiver = new ps.reso.instaeclipse.utils.ipc.CompanionReceiver() {
            @Override
            protected void onCommand(Context ctx, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                if (action != null && action.startsWith("ps.reso.instaeclipse.ACTION_UPDATE_PREF")
                        && !ps.reso.instaeclipse.utils.ipc.PrefBatch.ACTION.equals(action)
                        && !ps.reso.instaeclipse.utils.ipc.ModuleReplies.isPreferenceUpdate(action,
                            intent.getStringExtra("key"), intent.getExtras() == null ? null : intent.getExtras().get("value"))) return;
                if ("ps.reso.instaeclipse.ACTION_UPDATE_PREF".equals(action)) {
                    String key = intent.getStringExtra("key");
                    ps.reso.instaeclipse.utils.core.CompanionSync.markApplied(ctx, key, intent.getLongExtra("ts", 0));
                    boolean value = intent.getBooleanExtra("value", false);
                    // A lock switched off in the app only goes off after the passcode in here.
                    if (!ps.reso.instaeclipse.mods.ui.LockOffPrompt.allowFromCompanion(ctx, key, value,
                            intent.getLongExtra("ts", System.currentTimeMillis()))) return;

                    ModuleLog.line("(InstaEclipse) Sync: Updating " + key + " to " + value);

                    android.content.SharedPreferences prefs = ctx.getSharedPreferences(ps.reso.instaeclipse.utils.core.SettingsManager.PREF_NAME, Context.MODE_PRIVATE);
                    prefs.edit().putBoolean(key, value).apply();

                    SettingsManager.loadAllFlags(ctx);
                    ps.reso.instaeclipse.mods.ui.ProfileMenuHook.refreshAllBars();
                    if ("airplaneMode".equals(key)) ps.reso.instaeclipse.mods.extras.AirplaneModeHook.apply();
                    if (ps.reso.instaeclipse.mods.ui.GlassLive.isGlassKey(key)) ps.reso.instaeclipse.mods.ui.GlassLive.notifyChanged();
                    FeatureManager.refreshFeatureStatus();
                    IgThemeHook.ensureInstalled();
                    IgThemeEngine.invalidate();
                    IgThemeHook.refreshCurrentActivity();

                } else if ("ps.reso.instaeclipse.ACTION_UPDATE_PREF_STRING".equals(action)) {
                    String key = intent.getStringExtra("key");
                    ps.reso.instaeclipse.utils.core.CompanionSync.markApplied(ctx, key, intent.getLongExtra("ts", 0));
                    String value = intent.getStringExtra("value");

                    ModuleLog.line("(InstaEclipse) Sync: Updating string pref " + key);

                    android.content.SharedPreferences prefs = ctx.getSharedPreferences(ps.reso.instaeclipse.utils.core.SettingsManager.PREF_NAME, Context.MODE_PRIVATE);
                    // Seen "New" pills are a union of both sides, never replaced.
                    if (ps.reso.instaeclipse.utils.feature.NewSeen.KEY.equals(key)) value = ps.reso.instaeclipse.utils.feature.NewSeen.merge(prefs.getString(key, ""), value);
                    prefs.edit().putString(key, value).apply();

                    SettingsManager.loadAllFlags(ctx);
                    ps.reso.instaeclipse.mods.ui.ProfileMenuHook.refreshAllBars();
                    if (ps.reso.instaeclipse.mods.ui.GlassLive.isGlassKey(key)) ps.reso.instaeclipse.mods.ui.GlassLive.notifyChanged();
                    IgThemeHook.ensureInstalled();
                    IgThemeEngine.invalidate();
                    IgThemeHook.refreshCurrentActivity();

                } else if ("ps.reso.instaeclipse.ACTION_UPDATE_PREF_INT".equals(action)) {
                    String key = intent.getStringExtra("key");
                    ps.reso.instaeclipse.utils.core.CompanionSync.markApplied(ctx, key, intent.getLongExtra("ts", 0));
                    int value = intent.getIntExtra("value", 0);

                    ModuleLog.line("(InstaEclipse) Sync: Updating int pref " + key + " to " + value);

                    android.content.SharedPreferences prefs = ctx.getSharedPreferences(ps.reso.instaeclipse.utils.core.SettingsManager.PREF_NAME, Context.MODE_PRIVATE);
                    prefs.edit().putInt(key, value).apply();

                    SettingsManager.loadAllFlags(ctx);
                    ps.reso.instaeclipse.mods.ui.ProfileMenuHook.refreshAllBars();
                    if (ps.reso.instaeclipse.mods.ui.GlassLive.isGlassKey(key)) ps.reso.instaeclipse.mods.ui.GlassLive.notifyChanged();
                    FeatureManager.refreshFeatureStatus();
                    IgThemeHook.ensureInstalled();
                    IgThemeEngine.invalidate();
                    IgThemeHook.refreshCurrentActivity();
                    // a character whose ring and chat are a downloaded pack: fetch it now, not on the next start
                    if (key != null && (key.startsWith("seekBar") || "reelSeekBarStyle".equals(key))) {
                        ps.reso.instaeclipse.ui.cosmetics.Cosmetics.ensureChosen(ctx);
                    }

                } else if (ps.reso.instaeclipse.utils.ipc.PrefBatch.ACTION.equals(action)) {
                    // Many settings at once (a restore in the app): each applied as its single
                    // update would be, then one refresh instead of one per setting.
                    Map<String, Object> values = ps.reso.instaeclipse.utils.ipc.PrefBatch.unpack(
                            intent.getBundleExtra(ps.reso.instaeclipse.utils.ipc.PrefBatch.EXTRA_PREFS));
                    if (values.isEmpty()) return;
                    long ts = intent.getLongExtra("ts", 0);
                    long lockTs = intent.getLongExtra("ts", System.currentTimeMillis());
                    android.content.SharedPreferences prefs = ctx.getSharedPreferences(ps.reso.instaeclipse.utils.core.SettingsManager.PREF_NAME, Context.MODE_PRIVATE);
                    android.content.SharedPreferences.Editor edit = prefs.edit();
                    boolean airplane = false, glass = false, cosmetics = false;
                    int applied = 0;
                    for (Map.Entry<String, Object> en : values.entrySet()) {
                        String key = en.getKey();
                        Object value = en.getValue();
                        ps.reso.instaeclipse.utils.core.CompanionSync.markApplied(edit, key, ts);
                        if (value instanceof Boolean) {
                            // A lock switched off in the app only goes off after the passcode in here.
                            if (!ps.reso.instaeclipse.mods.ui.LockOffPrompt.allowFromCompanion(ctx, key, value, lockTs)) continue;
                            edit.putBoolean(key, (Boolean) value);
                            if ("airplaneMode".equals(key)) airplane = true;
                        } else if (value instanceof Integer) {
                            edit.putInt(key, (Integer) value);
                            if (key.startsWith("seekBar") || "reelSeekBarStyle".equals(key)) cosmetics = true;
                        } else {
                            String text = (String) value;
                            // Seen "New" pills are a union of both sides, never replaced.
                            if (ps.reso.instaeclipse.utils.feature.NewSeen.KEY.equals(key)) text = ps.reso.instaeclipse.utils.feature.NewSeen.merge(prefs.getString(key, ""), text);
                            edit.putString(key, text);
                        }
                        if (ps.reso.instaeclipse.mods.ui.GlassLive.isGlassKey(key)) glass = true;
                        applied++;
                    }
                    edit.apply();
                    ModuleLog.line("(InstaEclipse) Sync: Updating " + applied + " settings at once");

                    SettingsManager.loadAllFlags(ctx);
                    ps.reso.instaeclipse.mods.ui.ProfileMenuHook.refreshAllBars();
                    if (airplane) ps.reso.instaeclipse.mods.extras.AirplaneModeHook.apply();
                    if (glass) ps.reso.instaeclipse.mods.ui.GlassLive.notifyChanged();
                    FeatureManager.refreshFeatureStatus();
                    IgThemeHook.ensureInstalled();
                    IgThemeEngine.invalidate();
                    IgThemeHook.refreshCurrentActivity();
                    // a character whose ring and chat are a downloaded pack: fetch it now, not on the next start
                    if (cosmetics) ps.reso.instaeclipse.ui.cosmetics.Cosmetics.ensureChosen(ctx);

                } else if (CommonUtils.ACTION_REQUEST_LOGS.equals(action)) {
                    // Re-attach/rewrite the companion-side mirror file first (covers the companion
                    // having cleared its data), then reply; the companion re-reads the file on
                    // reply and only uses the inline text as a fallback.
                    Logging.refreshMirror(ctx, () -> {
                        try {
                            Intent reply = new Intent(CommonUtils.ACTION_LOGS_REPLY);
                            reply.setPackage(CommonUtils.MY_PACKAGE_NAME);
                            // Mirror active -> companion reads the file; skip the big (binder-limited) extra.
                            reply.putExtra(CommonUtils.EXTRA_LOG_TEXT, Logging.isMirrorActive() ? "" : Logging.getSnapshotForIpc());
                            reply.putExtra(CommonUtils.EXTRA_LOG_SOURCE, ctx.getPackageName());
                            ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                            ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());
                        } catch (Throwable t) {
                            Intent reply = new Intent(CommonUtils.ACTION_LOGS_REPLY);
                            reply.setPackage(CommonUtils.MY_PACKAGE_NAME);
                            reply.putExtra(CommonUtils.EXTRA_LOG_ERROR, "Logs are unavailable");
                            reply.putExtra(CommonUtils.EXTRA_LOG_SOURCE, ctx.getPackageName());
                            ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                            ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());
                        }
                    });

                } else if (CommonUtils.ACTION_CLEAR_LOGS.equals(action)) {
                    Logging.clear();

                } else if (ps.reso.instaeclipse.utils.ipc.HostCommands.ACTION_RESTART.equals(action)) {
                    // The app's "Restart Instagram": Instagram quits itself and the app opens it again.
                    ps.reso.instaeclipse.utils.ipc.HostCommands.onRestart(ctx, intent);

                } else if (ps.reso.instaeclipse.utils.ipc.LockCommands.ACTION_LOCK_OFF.equals(action)) {
                    // The app's "turn this lock off": Instagram asks for its own passcode first.
                    ps.reso.instaeclipse.utils.ipc.LockCommands.onLockOff(ctx, intent);

                } else if (ps.reso.instaeclipse.utils.ipc.HostCommands.ACTION_FLUSH_CRASHES.equals(action)) {
                    ps.reso.instaeclipse.utils.ipc.HostCommands.onFlushCrashes(ctx, intent);

                } else if (ps.reso.instaeclipse.mods.misc.OwnUpdate.ACTION.equals(action)) {
                    // the Analyzer screen's Update / Quick check: run on screen in Instagram
                    ps.reso.instaeclipse.mods.misc.OwnUpdate.onCommand(ctx, intent);

                } else if (CommonUtils.ACTION_REQUEST_DIAGNOSTICS.equals(action)) {
                    FeatureManager.refreshFeatureStatus();
                    Intent reply = new Intent(CommonUtils.ACTION_DIAGNOSTICS_REPLY);
                    reply.setPackage(CommonUtils.MY_PACKAGE_NAME);
                    reply.putExtra(CommonUtils.EXTRA_DIAGNOSTICS_REPORT, diagnosticReport(ctx));
                    Bundle support = new Bundle();
                    ps.reso.instaeclipse.utils.core.SupportMemory.describe(ctx, support);
                    reply.putExtras(support);
                    ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                    ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());

                } else if ("ps.reso.instaeclipse.ACTION_REQUEST_PREFS".equals(action)) {
                    ModuleLog.line("(InstaEclipse) Sync: Companion app requested current preferences.");

                    android.content.SharedPreferences prefs = ctx.getSharedPreferences(ps.reso.instaeclipse.utils.core.SettingsManager.PREF_NAME, Context.MODE_PRIVATE);
                    Intent reply = new Intent("ps.reso.instaeclipse.ACTION_SEND_PREFS");
                    reply.setPackage("ps.reso.instaeclipse");

                    Bundle bundle = new Bundle();
                    for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                        // The lock passcode hash and its salt never leave Instagram's process.
                        if ("lockDirectPasscode".equals(entry.getKey()) || "lockDirectSalt".equals(entry.getKey())) continue;
                        // Change stamps, so the companion keeps its own newer changes (PrefsMerge).
                        if (ps.reso.instaeclipse.utils.core.PrefsMerge.isSharedStamp(entry.getKey(), entry.getValue())) {
                            bundle.putLong(entry.getKey(), (Long) entry.getValue());
                        } else if (entry.getValue() instanceof Boolean) {
                            bundle.putBoolean(entry.getKey(), (Boolean) entry.getValue());
                        } else if (entry.getValue() instanceof String) {
                            bundle.putString(entry.getKey(), (String) entry.getValue());
                        } else if (entry.getValue() instanceof Integer) {
                            bundle.putInt(entry.getKey(), (Integer) entry.getValue());
                        }
                    }
                    ps.reso.instaeclipse.utils.core.SupportMemory.describe(ctx, bundle);
                    reply.putExtras(bundle);
                    // Framework signal (C-18): this process reached the sync receiver only
                    // through the modern path. Bookkeeping extra, dropped by PrefsMerge.
                    reply.putExtra(ps.reso.instaeclipse.utils.core.CommonUtils.EXTRA_FRAMEWORK,
                            ps.reso.instaeclipse.utils.core.CommonUtils.FRAMEWORK_MODERN);
                    reply.putExtra(ps.reso.instaeclipse.utils.core.CommonUtils.EXTRA_OTA, ps.reso.instaeclipse.BuildConfig.OTA_NUMBER);
                    reply.putExtra(ps.reso.instaeclipse.utils.core.CommonUtils.EXTRA_TESTED,
                            String.join(",", ps.reso.instaeclipse.utils.core.IgCompat.CHECKED_OFFLINE));
                    ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                            ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());

                } else if ("ps.reso.instaeclipse.ACTION_EXPORT_CONFIG".equals(action)) {
                    ModuleLog.line("(InstaEclipse) Sync: Companion app requested Dev Config export.");
                    try {
                        java.io.File source = new java.io.File(ctx.getFilesDir(), "mobileconfig/mc_overrides.json");
                        if (!source.exists()) {
                            ModuleLog.line("(InstaEclipse) Export: mc_overrides.json not found.");
                            Intent reply = new Intent("ps.reso.instaeclipse.ACTION_SEND_CONFIG");
                            reply.setPackage("ps.reso.instaeclipse");
                            reply.putExtra("error", "mc_overrides.json not found.");
                            ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                            ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());
                            return;
                        }
                        String json;
                        try (java.io.InputStream input = new java.io.FileInputStream(source)) {
                            json = ps.reso.instaeclipse.utils.ipc.BrokerPayload.readConfig(input);
                        }
                        Intent reply = new Intent("ps.reso.instaeclipse.ACTION_SEND_CONFIG");
                        reply.setPackage("ps.reso.instaeclipse");
                        reply.putExtra("json_content", json);
                        ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                            ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());
                        ModuleLog.line("(InstaEclipse) Export: config reply sent to companion.");
                    } catch (Exception e) {
                        Intent reply = new Intent("ps.reso.instaeclipse.ACTION_SEND_CONFIG");
                        reply.putExtra("error", "Configuration could not be read or exceeds the supported size");
                        ps.reso.instaeclipse.utils.core.IpcSecurity.echoNonce(intent, reply);
                        ps.reso.instaeclipse.utils.ipc.ModuleReplies.reply(intent, reply.getExtras());
                        ModuleLog.error("(InstaEclipse | Config) Configuration export failed");
                    }

                } else if ("ps.reso.instaeclipse.ACTION_BACKUP_SETTINGS".equals(action)) {
                    ModuleLog.line("(InstaEclipse) Sync: Companion app requested Settings backup.");
                    try {
                        String json = ps.reso.instaeclipse.utils.backup.SettingsBackupManager.toJson();
                        Intent exportIntent = new Intent();
                        exportIntent.setComponent(new android.content.ComponentName("ps.reso.instaeclipse", "ps.reso.instaeclipse.mods.devops.config.JsonExportActivity"));
                        exportIntent.putExtra("json_content", json);
                        exportIntent.putExtra("file_name", "instaeclipse_settings.json");
                        exportIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ps.reso.instaeclipse.utils.ipc.CompanionBridge.launchActivity(ps.reso.instaeclipse.mods.ui.UIHookManager.getCurrentActivity(), exportIntent);
                    } catch (Exception e) {
                        ModuleLog.error("(InstaEclipse) Failed to create backup: " + e.getMessage());
                    }
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction("ps.reso.instaeclipse.ACTION_UPDATE_PREF");
        filter.addAction("ps.reso.instaeclipse.ACTION_UPDATE_PREF_STRING");
        filter.addAction("ps.reso.instaeclipse.ACTION_UPDATE_PREF_INT");
        filter.addAction(ps.reso.instaeclipse.utils.ipc.PrefBatch.ACTION);
        filter.addAction(CommonUtils.ACTION_REQUEST_LOGS);
        filter.addAction(CommonUtils.ACTION_CLEAR_LOGS);
        filter.addAction(CommonUtils.ACTION_REQUEST_DIAGNOSTICS);
        filter.addAction("ps.reso.instaeclipse.ACTION_REQUEST_PREFS");
        filter.addAction("ps.reso.instaeclipse.ACTION_EXPORT_CONFIG");
        filter.addAction("ps.reso.instaeclipse.ACTION_BACKUP_SETTINGS");
        filter.addAction(ps.reso.instaeclipse.utils.ipc.HostCommands.ACTION_RESTART);
        filter.addAction(ps.reso.instaeclipse.utils.ipc.HostCommands.ACTION_FLUSH_CRASHES);
        filter.addAction(ps.reso.instaeclipse.utils.ipc.LockCommands.ACTION_LOCK_OFF);
        filter.addAction(ps.reso.instaeclipse.mods.misc.OwnUpdate.ACTION);

        // Only the companion (holding the signature permission) can reach this receiver.
        ps.reso.instaeclipse.utils.core.IpcSecurity.registerCompanionOnlyReceiver(context, receiver, filter);
    }
}
