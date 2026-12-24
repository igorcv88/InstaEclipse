package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;


import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.KeyStore;
import java.security.Security;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.bouncycastle.jce.provider.BouncyCastleProvider;

import ps.reso.instaeclipse.utils.ipc.CloneTrust;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import org.lsposed.lspatch.share.Constants;
import org.lsposed.patch.ApkPatcher;
import org.lsposed.patch.KeystoreSpec;
import org.lsposed.patch.PatchSpec;
import org.lsposed.patch.util.Logger;

/**
 * Runs one embedded (non-manager) patch job on a background thread: copies the picked
 * base apk into cache, embeds this app's own apk as the module, patches it, signs it with
 * this phone's key ({@link PatchKey}), verifies the result, and optionally copies it to the
 * folder the user picked. Every failure is written to the companion log with its
 * stack trace, and the listener also receives a short technical reason that the
 * screen shows under the localised status line.
 */
public final class ApkPatchWorker {

    public interface Listener {
        /**
         * A checklist step runs, with what it is doing now ({@code detail}, may be null) and its
         * own real progress 0..100, or -1 when its length can't be told.
         */
        void onStep(PatchSteps.Step step, @androidx.annotation.Nullable String detail, int percent);

        /** What the picked file turned out to be: a bundle (so it gets packed) and whether a copy is saved. */
        default void onPlan(boolean bundle, boolean save) { }

        /** A line for the patch log (already free of personal data). */
        default void onLog(String line) { }

        /** The version read from the file; asked about with {@link #onAsk} when it needs an answer. */
        default void onVersion(PatchVersion.Check check) { }

        /** The worker waits until {@link ApkPatchWorker#answer} or {@link ApkPatchWorker#cancel}. */
        default void onAsk(PatchVersion.Check check) { }

        /** {@code copy} is how saving the asked-for copy went, null when none was asked for. */
        void onSuccess(File patchedApk, String packageName, String versionName, long versionCode,
                       @androidx.annotation.Nullable PatchedCopy.Result copy);

        /** Failure with a short technical reason (may be null for plain rejections). */
        void onFailure(int statusRes, String detail);

        void onCancelled();

        /** A mod, all signed by {@code signer}. Nothing was patched; see {@link #allow}. */
        void onMod(String packageName, String signer);
    }

    private static final int COPY_BUFFER = 256 * 1024;

    private static final String ASSETS_DIR_NAME = "patcher-assets";
    // One built-in signing key (same key material, alias and password in every
    // form), converted off-device into each format the patch library's loader
    // can ask for at runtime (see prepareKeystoreFile).
    private static final String KEYSTORE_P12_RESOURCE = "assets/lspatch/keystore.p12";
    private static final String KEYSTORE_BKS_RESOURCE = "assets/lspatch/keystore.bks";
    private static final String KEYSTORE_UBER_RESOURCE = "assets/lspatch/keystore.uber";
    private static final String PUBLIC_XML_RESOURCE = "assets/public.xml";
    // The patch library writes the metaloader dex into the output apk under
    // this root entry name, not under its asset path. Accepted in verify only
    // when its size equals the staged metaloader asset size (see
    // verifyResult) - a root dex of any other size is not the metaloader.
    private static final String META_LOADER_OUTPUT_ENTRY = "classes.dex";
    // The library reads these through its own classloader (getResourceAsStream);
    // they are also staged into cache by extractAsset() for the pre-flight probe.
    private static final String[] LOADER_RESOURCE_PATHS = {
            Constants.LOADER_DEX_ASSET_PATH,
            Constants.META_LOADER_DEX_ASSET_PATH,
            "assets/lspatch/so/armeabi-v7a/liblspatch.so",
            "assets/lspatch/so/arm64-v8a/liblspatch.so",
            "assets/lspatch/so/x86/liblspatch.so",
            "assets/lspatch/so/x86_64/liblspatch.so"
    };

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile String allowedSigner;
    /** The thread running the job, so Stop can cut the patch library's file writes short. */
    private volatile Thread runner;
    /** Guards {@link #inLibrary}: an interrupt only ever lands inside the library's own run. */
    private final Object interruptLock = new Object();
    private boolean inLibrary;
    /** The user's answer to the version question: 0 waiting, 1 go on, 2 stop. */
    private final java.util.concurrent.atomic.AtomicInteger versionAnswer = new java.util.concurrent.atomic.AtomicInteger();

    public ApkPatchWorker(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /** @param copy where a copy of the patched file goes, or null for none */
    public void start(Uri sourceUri, String sourceName, PatchedCopy.Target copy) {
        executor.execute(() -> run(new Source() {
            @Override public void copyTo(File dest) throws IOException { copyUriToFile(sourceUri, dest); }
            @Override public long size() { return declaredSize(sourceUri); }
            @Override public boolean bundle() { return PatchTargetValidator.isBundleFileName(sourceName); }
        }, sourceName, copy));
    }

    /** Patches the Instagram on this phone, or the original inside one that was patched before. */
    public void startInstalled(String pkg, String version, PatchedCopy.Target copy) {
        executor.execute(() -> run(new Source() {
            @Override public void copyTo(File dest) throws IOException { InstalledInstagram.pack(context, pkg, dest); }
            @Override public long size() { return installedSize(pkg); }
            @Override public boolean bundle() { return true; }
        }, "instagram-" + version + ".apks", copy));
    }

    private interface Source {
        void copyTo(File dest) throws IOException;
        /** Bytes it will take once copied, -1 when that can't be told before copying. */
        long size();
        /** A first guess before the file is opened: patched as a bundle (needs more room). */
        boolean bundle();
    }

    /** The installed apk and its parts together, -1 when they can't be read. */
    private long installedSize(String pkg) {
        try {
            android.content.pm.ApplicationInfo app = context.getPackageManager().getApplicationInfo(pkg, 0);
            long total = new File(app.sourceDir).length();
            // Patched before: what gets copied is the original kept inside, not the whole file.
            try (ZipFile zip = new ZipFile(app.sourceDir)) {
                ZipEntry origin = zip.getEntry(Constants.ORIGINAL_APK_ASSET_PATH);
                if (origin != null && origin.getSize() > 0) total = origin.getSize();
            } catch (IOException ignored) {
                // Unreadable here: the size of the file itself is the safe guess.
            }
            if (app.splitSourceDirs != null) for (String split : app.splitSourceDirs) total += new File(split).length();
            return total > 0 ? total : -1;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return -1;
        }
    }

    /** The user already said to patch this exact version anyway (same name and code): don't ask again. */
    public ApkPatchWorker allowVersion(@androidx.annotation.Nullable PatchVersion.Check answered) {
        allowedVersion = answered;
        return this;
    }

    private volatile PatchVersion.Check allowedVersion;

    /** The user read the warning and accepts a mod signed by exactly this key. */
    public ApkPatchWorker allow(String signer) {
        allowedSigner = signer;
        return this;
    }

    private volatile String clonePkg;
    private volatile String cloneLabel;

    /**
     * Installs as a separate app: the patched Instagram gets package name {@code pkg} and,
     * when {@code label} isn't blank, that name on the launcher. Null {@code pkg} patches
     * Instagram as itself.
     */
    public ApkPatchWorker cloneAs(@androidx.annotation.Nullable String pkg,
                                  @androidx.annotation.Nullable String label) {
        clonePkg = pkg == null ? null : pkg.trim();
        cloneLabel = label;
        return this;
    }

    /**
     * Stops as soon as it is safe: between steps and parts, and inside the patch library's long
     * file write, which is cut short (its half-written files are deleted afterwards).
     */
    public void cancel() {
        cancelled.set(true);
        synchronized (interruptLock) {
            Thread t = runner;
            if (inLibrary && t != null) t.interrupt();
        }
    }

    /** The user's answer to {@link Listener#onAsk}: go on with this version, or stop. */
    public void answer(boolean goOn) {
        versionAnswer.compareAndSet(0, goOn ? 1 : 2);
    }

    /** Writes to the companion log and to the patch log on the screen. */
    private void log(String msg) {
        ModuleLog.line("[patcher] " + msg);
        String line = ps.reso.instaeclipse.utils.log.LogRedact.line("[patcher] " + msg);
        main.post(() -> listener.onLog(line));
    }

    private void logError(String msg, Throwable e) {
        log(msg, e);
    }

    /** A caught failure without its stack trace: written also in the release build. */
    private void logError(String msg) {
        ModuleLog.error("[patcher] " + msg);
        String line = ps.reso.instaeclipse.utils.log.LogRedact.line("[patcher] " + msg);
        main.post(() -> listener.onLog(line));
    }

    private void log(String msg, Throwable e) {
        ModuleLog.error("[patcher] " + msg, e);
        String line = ps.reso.instaeclipse.utils.log.LogRedact.line("[patcher] " + msg + ": " + shortReason(e));
        main.post(() -> listener.onLog(line));
    }

    private void step(PatchSteps.Step step, String detail, int percent) {
        main.post(() -> listener.onStep(step, detail, percent));
    }

    private void step(PatchSteps.Step step) {
        step(step, null, -1);
    }

    public void shutdown() {
        cancelled.set(true);
        executor.shutdownNow();
    }

    private void run(Source source, String sourceName, PatchedCopy.Target copyTo) {
        runner = Thread.currentThread();
        File workDir = new File(context.getCacheDir(), "patcher");
        boolean ok = false;
        try {
            if (cancelled.get()) { postCancelled(); return; }
            //noinspection ResultOfMethodCallIgnored
            workDir.mkdirs();
            // The last patched file is no longer needed once a new patch starts.
            InstagramFile.clear(keptDir(context));
            clean(workDir, null);
            File input = new File(workDir, "patch-input.apk");

            step(PatchSteps.Step.COPY);
            // Room for the copy and everything patching adds, checked before anything is written.
            long expected = source.size();
            if (expected > 0) {
                long missing = expected + spaceNeeded(expected, source.bundle()) - workDir.getUsableSpace();
                log("space before copy size=" + expected + " free=" + workDir.getUsableSpace()
                        + " missing=" + Math.max(0, missing));
                if (missing > 0) {
                    postFailure(ps.reso.instaeclipse.R.string.patcher_err_space,
                            android.text.format.Formatter.formatShortFileSize(context, missing));
                    return;
                }
            }
            source.copyTo(input);
            if (cancelled.get()) { postCancelled(); return; }

            step(PatchSteps.Step.CHECK);
            // Inspect the picked file before any patching: single apk vs split
            // bundle, already-patched markers, zip corruption. This replaces the
            // old name-only split rejection and catches already-patched apks
            // (nested assets/lspatch/origin.apk) with a clean message instead of
            // the library's cryptic overlapping-zip stack trace.
            PatchInputInspector.Inspection inputInspection =
                    PatchInputInspector.inspect(input, sourceName);
            log("input kind=" + inputInspection.kind
                    + " entries=" + inputInspection.entryCount
                    + " apkEntries=" + inputInspection.apkEntries
                    + " base=" + inputInspection.baseEntry
                    + " markers=" + inputInspection.markers);
            if (inputInspection.kind == PatchInputInspector.InputKind.NOT_A_ZIP) {
                log("target rejected: NOT_AN_APK");
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_not_apk);
                return;
            }
            if (inputInspection.kind == PatchInputInspector.InputKind.CORRUPT) {
                log("target rejected: CORRUPT_INPUT markers="
                        + inputInspection.markers);
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_corrupt);
                return;
            }
            if (inputInspection.alreadyPatched()) {
                log("target rejected: ALREADY_PATCHED markers="
                        + inputInspection.markers);
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_already_patched);
                return;
            }
            boolean isBundle = inputInspection.kind == PatchInputInspector.InputKind.BUNDLE;
            boolean saving = copyTo != null;
            main.post(() -> listener.onPlan(isBundle, saving));
            long missing = spaceNeeded(input.length(), isBundle) - workDir.getUsableSpace();
            if (missing > 0) {
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_space,
                        android.text.format.Formatter.formatShortFileSize(context, missing));
                return;
            }
            List<File> stagedFiles = null;
            List<String> stagedEntries = null;
            PackageInfo parsed;
            if (isBundle) {
                File bundleDir = new File(workDir, "patch-bundle-input");
                //noinspection ResultOfMethodCallIgnored
                bundleDir.mkdirs();
                stagedFiles = new ArrayList<>();
                stagedEntries = new ArrayList<>();
                Set<String> usedNames = new HashSet<>();
                // Base first: the patch library iterates the spec list in order,
                // and the base must land at outputs.get(0) for verification below.
                List<String> orderedEntries = new ArrayList<>();
                orderedEntries.add(inputInspection.baseEntry);
                for (String entry : inputInspection.apkEntries) {
                    if (!entry.equals(inputInspection.baseEntry)) orderedEntries.add(entry);
                }
                for (String entry : orderedEntries) {
                    if (cancelled.get()) { postCancelled(); return; }
                    boolean entryIsBase = entry.equals(inputInspection.baseEntry);
                    String stagedName = PatchInputInspector.stagedPatcherFileName(
                            entry, entryIsBase, usedNames);
                    File staged = new File(bundleDir, stagedName);
                    PatchInputInspector.extractEntry(input, entry, staged);
                    stagedFiles.add(staged);
                    stagedEntries.add(entry);
                    log("bundle entry staged entry=" + entry
                            + " as=" + stagedName + " bytes=" + staged.length()
                            + " base=" + entryIsBase);
                }
                PatchInputInspector.Inspection bad =
                        PatchInputInspector.firstAlreadyPatched(stagedFiles);
                if (bad != null) {
                    if (bad.kind == PatchInputInspector.InputKind.CORRUPT) {
                        log("target rejected: CORRUPT_INPUT markers="
                                + bad.markers);
                        postFailure(ps.reso.instaeclipse.R.string.patcher_err_corrupt);
                    } else {
                        log("target rejected: ALREADY_PATCHED markers="
                                + bad.markers);
                        postFailure(ps.reso.instaeclipse.R.string.patcher_err_already_patched);
                    }
                    return;
                }
                parsed = parseApk(stagedFiles.get(0));
            } else {
                parsed = parseApk(input);
            }
            String pkg = parsed == null ? null : parsed.packageName;
            PatchTargetValidator.Verdict verdict = PatchTargetValidator.validate(sourceName, pkg);
            if (!verdict.ok()) {
                log("target rejected: " + verdict.rejection + " pkg=" + pkg);
                postFailure(rejectionRes(verdict.rejection));
                return;
            }
            String clone = clonePkg;
            String label = cloneLabel;
            // The package the patched app is installed under: the clone's name when making one.
            String targetPkg = clone != null ? clone : pkg;
            if (!versionAllowed(parsed, targetPkg)) {
                postCancelled();
                return;
            }
            // The key every part gets signed with: a broken one fails here, not after the long part.
            try {
                PatchKey.loadOrCreate(InstalledInstagram.keyDir(context));
            } catch (IOException e) {
                logError("signing key can't be read", e);
                postFailure(ps.reso.instaeclipse.R.string.patch_err_key);
                return;
            }
            if (!trustedSource(pkg, isBundle ? stagedFiles : Collections.singletonList(input))) return;
            if (clone != null) {
                // Only after the checks above, which judge the file as Instagram made it.
                CloneRename.Problem problem = CloneRename.checkName(clone);
                if (problem != CloneRename.Problem.NONE) {
                    log("clone rename refused: " + problem + " pkg=" + clone);
                    postFailure(ps.reso.instaeclipse.R.string.patcher_status_failed, "bad package name");
                    return;
                }
                int changes = 0;
                List<File> parts = isBundle ? stagedFiles : Collections.singletonList(input);
                for (File part : parts) {
                    if (cancelled.get()) { postCancelled(); return; }
                    CloneRename.Result renamed = CloneRename.renameApk(part, pkg, clone, label);
                    changes += renamed.changes.size();
                    if (!renamed.foreignPermissions.isEmpty()) {
                        log("clone renamed permissions defined outside the package: "
                                + renamed.foreignPermissions);
                    }
                }
                log("clone rename to " + clone + " parts=" + parts.size() + " changes=" + changes);
            }

            File module = ownApkFile();
            if (module == null || !module.isFile()) {
                log("own apk to embed was not found");
                postFailure(ps.reso.instaeclipse.R.string.patcher_status_module_missing);
                return;
            }

            step(PatchSteps.Step.PATCH);
            log("patch start inputBytes=" + input.length() + " pkg=" + targetPkg
                    + " bundle=" + isBundle);
            File assetsDir = new File(workDir, ASSETS_DIR_NAME);
            //noinspection ResultOfMethodCallIgnored
            assetsDir.mkdirs();
            ensureBouncyCastleProvider();
            File keystore = prepareKeystoreFile(assetsDir);
            long metaLoaderBytes = -1;
            for (String resource : LOADER_RESOURCE_PATHS) {
                File staged = extractAsset(assetsDir, resource);
                if (Constants.META_LOADER_DEX_ASSET_PATH.equals(resource)) {
                    metaLoaderBytes = staged.length();
                }
            }
            try {
                extractAsset(assetsDir, PUBLIC_XML_RESOURCE);
            } catch (IOException e) {
                logError("public.xml staging failed (probe-only resource)", e);
            }
            probeClasspathResources();

            PatchSpec.Builder specBuilder = PatchSpec.builder()
                    .outputDir(workDir)
                    .useManager(false)
                    .modules(Collections.singletonList(module))
                    // Built-in defaults of the patch library (see prepareKeystoreFile).
                    .keystore(KeystoreSpec.of(keystore, "123456", "key0", "123456"))
                    .sigBypassLevel(Constants.SIGBYPASS_LV_DISABLE)
                    .forceOverwrite(true)
                    .verbose(false);
            if (isBundle) {
                // The library's own multi-apk path (PatchSpec.apks): the base gets
                // the full injection, split_* files are only re-packed/re-signed.
                specBuilder.apks(stagedFiles);
            } else {
                specBuilder.apk(input);
            }
            PatchSpec spec = specBuilder.build();
            Logger logger = new Logger() {
                @Override public void d(String message) { ModuleLog.probe("[patcher] " + message); }
                @Override public void i(String message) { if (!cancelled.get()) log(message); }
                @Override public void e(String message) { if (!cancelled.get()) log("error: " + message); }
                @Override public void stage(Stage stage, int index, int total) {
                    // Between the library's own stages and parts is a safe place to stop.
                    if (cancelled.get()) throw new PatchCancelled();
                    // index/total count apk files, not how far the work is: the base is most of
                    // it, so no percentage, only what it is doing.
                    step(PatchSteps.Step.PATCH, stageText(stage, index, total), -1);
                }
            };
            java.util.List<File> outputs;
            synchronized (interruptLock) {
                if (cancelled.get()) throw new PatchCancelled();
                inLibrary = true;
            }
            try {
                outputs = new ApkPatcher(logger, spec).patch();
            } finally {
                synchronized (interruptLock) {
                    inLibrary = false;
                }
                // A Stop that came in the library's last moment must not reach our own code.
                //noinspection ResultOfMethodCallIgnored
                Thread.interrupted();
            }
            if (cancelled.get()) { postCancelled(); return; }
            if (outputs == null || outputs.isEmpty() || !outputs.get(0).isFile()) {
                log("patcher returned no output file");
                postFailure(ps.reso.instaeclipse.R.string.patcher_status_failed,
                        "patcher returned no output");
                return;
            }
            if (isBundle && outputs.size() != stagedFiles.size()) {
                log("patcher bundle output count mismatch outputs="
                        + outputs.size() + " staged=" + stagedFiles.size());
                postFailure(ps.reso.instaeclipse.R.string.patcher_status_failed,
                        "patcher bundle output count mismatch");
                return;
            }
            // Base was staged first, and the library returns outputs in spec
            // order, so outputs.get(0) is the patched base in both paths.
            File patched = outputs.get(0);

            step(PatchSteps.Step.PATCH, context.getString(ps.reso.instaeclipse.R.string.patcher_status_verifying), -1);
            String verifyDetail = verifyResult(patched, targetPkg, metaLoaderBytes);
            if (verifyDetail != null) {
                log("verify failed: " + verifyDetail
                        + " file=" + patched.getAbsolutePath());
                postFailure(ps.reso.instaeclipse.R.string.patcher_status_verify_failed,
                        verifyDetail);
                return;
            }
            step(PatchSteps.Step.SIGN, null, 0);
            String signDetail = sign(outputs, targetPkg);
            if (signDetail != null) {
                log("signing check failed: " + signDetail);
                postFailure(ps.reso.instaeclipse.R.string.patcher_status_verify_failed, signDetail);
                return;
            }
            log("patch ok output=" + patched.getName()
                    + " bytes=" + patched.length() + " bundle=" + isBundle);

            File successFile = patched;
            if (isBundle) {
                step(PatchSteps.Step.PACK);
                Map<String, File> replacements = new LinkedHashMap<>();
                for (int i = 0; i < stagedEntries.size(); i++) {
                    replacements.put(stagedEntries.get(i), outputs.get(i));
                }
                File bundleOutput = new File(workDir, PatchTargetValidator.patchedBundleFileName(
                        sourceName, org.lsposed.lspatch.share.LSPConfig.instance.VERSION_CODE));
                PatchInputInspector.writeBundle(input, replacements, bundleOutput);
                if (cancelled.get()) { postCancelled(); return; }
                String bundleDetail = verifyBundle(bundleOutput, inputInspection);
                if (bundleDetail != null) {
                    log("bundle verify failed: " + bundleDetail
                            + " file=" + bundleOutput.getAbsolutePath());
                    postFailure(ps.reso.instaeclipse.R.string.patcher_status_verify_failed,
                            bundleDetail);
                    return;
                }
                log("bundle ok output=" + bundleOutput.getName()
                        + " bytes=" + bundleOutput.length()
                        + " entries=" + inputInspection.entryCount);
                successFile = bundleOutput;
            }

            PatchedCopy.Result copy = null;
            if (copyTo != null && !cancelled.get()) {
                step(PatchSteps.Step.SAVE);
                String name = PatchedCopy.nameFor(successFile, sourceName);
                try {
                    // A failed copy must not fail the patch: the file here is still installable.
                    copy = PatchedCopy.save(context, successFile, name, copyTo, cancelled::get);
                } catch (PatchedCopy.Stopped e) {
                    throw new PatchCancelled();
                }
            }
            if (cancelled.get()) { postCancelled(); return; }
            clean(workDir, successFile);
            successFile = keep(context, successFile);
            String version = parsed.versionName == null ? "" : parsed.versionName;
            File success = successFile;
            long code = parsed.getLongVersionCode();
            PatchedCopy.Result saved = copy;
            ok = true;
            main.post(() -> listener.onSuccess(success, targetPkg, version, code, saved));
        } catch (PatchCancelled e) {
            postCancelled();
        } catch (Throwable e) {
            boolean stopped = cancelled.get();
            if (stopped) logError("stopped by the user (" + e.getClass().getSimpleName() + ")");
            else logError("patch failed", e);
            if (stopped) postCancelled();
            else if (PatchErrors.of(e) == PatchErrors.Cause.NO_SPACE) {
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_full, shortReason(e));
            } else if (PatchErrors.of(e) == PatchErrors.Cause.NO_MEMORY) {
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_memory, shortReason(e));
            } else if (PatchErrors.of(e) == PatchErrors.Cause.FILE_GONE) {
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_file_gone, shortReason(e));
            } else if (PatchInputInspector.isDamagedData(e)) {
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_damaged);
            } else if (PatchInputInspector.isZipCorruption(e)) {
                // Overlapping/corrupt zip input: clean message for the user,
                // the full stack stays in the log above.
                postFailure(ps.reso.instaeclipse.R.string.patcher_err_corrupt);
            } else postFailure(ps.reso.instaeclipse.R.string.patcher_status_failed,
                    shortReason(e));
        } finally {
            // A run that didn't finish leaves nothing big behind (the next one would delete it anyway).
            if (!ok) {
                try {
                    clean(workDir, null);
                } catch (RuntimeException ignored) { }
            }
            runner = null;
        }
    }

    /**
     * Reads the version from the file itself and, when InstaEclipse wasn't checked on it or it is
     * older than the copy on the phone it would replace ({@code installedPkg}, the clone's name
     * when making one), waits for the user's answer. False when they stop.
     */
    private boolean versionAllowed(PackageInfo parsed, String installedPkg) {
        String version = parsed.versionName;
        long code = parsed.getLongVersionCode();
        String installedVersion = null;
        long installedCode = -1;
        try {
            PackageInfo have = context.getPackageManager().getPackageInfo(installedPkg, 0);
            installedVersion = have.versionName;
            installedCode = have.getLongVersionCode();
        } catch (PackageManager.NameNotFoundException ignored) {
            // Not on this phone: nothing to be older than.
        }
        PatchVersion.Check check = PatchVersion.judge(version, code,
                ps.reso.instaeclipse.utils.core.IgCompat.classify(version), installedVersion, installedCode);
        log("version file=" + version + " (" + code + ") support=" + check.support
                + " installed=" + installedVersion + " (" + installedCode + ")"
                + " olderThanInstalled=" + check.olderThanInstalled());
        main.post(() -> listener.onVersion(check));
        if (!check.needsAnswer()) return true;
        PatchVersion.Check before = allowedVersion;
        if (before != null && before.code == check.code && java.util.Objects.equals(before.version, check.version)) {
            log("version answered before: patch anyway");
            return true;
        }
        versionAnswer.set(0);
        main.post(() -> listener.onAsk(check));
        while (versionAnswer.get() == 0) {
            if (cancelled.get()) return false;
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                return false;
            }
        }
        boolean go = versionAnswer.get() == 1;
        log("version answer: " + (go ? "patch anyway" : "stop"));
        return go;
    }

    /** What the library is doing, with the part for a bundle ("Part 2 of 14: Signing…"). */
    private String stageText(Logger.Stage stage, int index, int total) {
        String text = context.getString(stageRes(stage));
        return total > 1 ? context.getString(ps.reso.instaeclipse.R.string.patch_part_of, index, total, text) : text;
    }

    /** False when patching has to stop; the listener was told why. */
    private boolean trustedSource(String pkg, List<File> parts) {
        List<PatchSource.Signer> signers = new ArrayList<>();
        try {
            for (File part : parts) {
                if (cancelled.get()) throw new PatchCancelled();
                signers.add(PatchSource.read(part));
            }
        } catch (IOException e) {
            logError("target rejected: signature", e);
            postFailure(ps.reso.instaeclipse.R.string.patch_err_signature);
            return false;
        }
        PatchSource.Result r = PatchSource.judge(pkg, signers);
        log("source " + r.answer + " parts=" + parts.size());
        switch (r.answer) {
            case META: return true;
            case ASK:
                if (r.signer.equals(allowedSigner)) return true;
                main.post(() -> listener.onMod(pkg, r.signer));
                return false;
            case MIXED: postFailure(ps.reso.instaeclipse.R.string.patch_err_mixed); return false;
            default: postFailure(ps.reso.instaeclipse.R.string.patch_err_signature); return false;
        }
    }

    /** The picked file, its parts, the patched parts and the new bundle, with room for what is added. */
    static long spaceNeeded(long input, boolean bundle) {
        return (bundle ? 4 : 2) * input + 150L * 1024 * 1024;
    }

    /** Where the patched file waits to be installed or saved: not the cache, which Android empties when it needs room. */
    static File keptDir(Context context) {
        return new File(context.getNoBackupFilesDir(), "patched");
    }

    /** Moves the patched file out of the cache; the cache copy stays when it can't be moved. */
    private File keep(Context context, File patched) {
        File dir = keptDir(context);
        InstagramFile.clear(dir);
        if (!dir.isDirectory() && !dir.mkdirs()) return patched;
        File kept = new File(dir, patched.getName());
        if (patched.renameTo(kept)) return kept;
        log("could not move the patched file out of the cache");
        return patched;
    }

    /** Deletes what earlier runs left behind, except {@code keep} and the small loader files. */
    private static void clean(File workDir, File keep) {
        File[] files = workDir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.equals(keep) || ASSETS_DIR_NAME.equals(f.getName())) continue;
            if (f.isDirectory()) InstagramFile.clear(f);
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /**
     * Puts this phone's signature on every part. When the installed app still has the public key
     * used before 1.0, the old key hands over, so Android updates it and the login stays. The patch
     * after that no longer mentions the old key, which takes away its last rights.
     * Returns null when Android reads the new signature back, else what went wrong.
     */
    private String sign(List<File> parts, String pkg) throws IOException {
        PatchKey key = PatchKey.loadOrCreate(InstalledInstagram.keyDir(context));
        PatchKey old = null;
        if (!key.sha256().equals(PatchKey.SHARED_SHA256) && CloneTrust.hasSharedKey(context, pkg)) {
            try (InputStream in = context.getAssets().open(KEYSTORE_P12_RESOURCE.substring("assets/".length()))) {
                old = PatchKey.read(in, "123456".toCharArray());
            }
        }
        long total = 0, done = 0;
        for (File part : parts) total += part.length();
        for (File part : parts) {
            if (cancelled.get()) throw new PatchCancelled();
            long size = part.length();
            ApkResigner.resign(part, key, old);
            done += size;
            // Real progress: the bytes of the parts signed so far.
            if (total > 0) step(PatchSteps.Step.SIGN, null, (int) (done * 100 / total));
        }
        log("signed parts=" + parts.size() + " handover=" + (old != null));
        PackageInfo read = context.getPackageManager().getPackageArchiveInfo(
                parts.get(0).getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (read == null || read.signingInfo == null) return "signature unreadable";
        for (android.content.pm.Signature s : read.signingInfo.getApkContentsSigners()) {
            try {
                if (java.util.Arrays.equals(s.toByteArray(), key.certificate.getEncoded())) return null;
            } catch (java.security.cert.CertificateEncodingException e) {
                throw new IOException(e);
            }
        }
        return "signed by another key";
    }

    private static String shortReason(Throwable e) {
        StringBuilder sb = new StringBuilder(e.getClass().getSimpleName());
        String msg = firstLine(e.getMessage());
        if (!msg.isEmpty()) sb.append(": ").append(msg);
        Throwable cause = e.getCause();
        if (cause != null && cause != e) {
            String causeMsg = firstLine(cause.getMessage());
            sb.append(" (").append(cause.getClass().getSimpleName());
            if (!causeMsg.isEmpty()) sb.append(": ").append(causeMsg);
            sb.append(')');
        }
        String detail = sb.toString();
        return detail.length() > 160 ? detail.substring(0, 160) : detail;
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int nl = s.indexOf('\n');
        return (nl >= 0 ? s.substring(0, nl) : s).trim();
    }

    private File ownApkFile() {
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(
                    context.getPackageName(), 0);
            return pi.applicationInfo == null ? null : new File(pi.applicationInfo.sourceDir);
        } catch (Exception e) {
            logError("could not locate own apk", e);
            return null;
        }
    }

    private PackageInfo parseApk(File apk) {
        try {
            return context.getPackageManager().getPackageArchiveInfo(
                    apk.getAbsolutePath(), 0);
        } catch (RuntimeException e) {
            logError("could not parse apk " + apk.getName(), e);
            return null;
        }
    }

    /**
     * Reopens the patched apk. Returns null when it carries the full embedded
     * payload (manifest, origin, loader dexes and config, at least 3 entries),
     * otherwise a short technical reason naming what is missing. The metaloader
     * counts as present either under its asset path, or as the root entry the
     * library actually writes it under - but only at exactly the staged
     * metaloader asset size; a root dex of any other size still fails.
     */
    private String verifyResult(File patched, String expectedPackage, long metaLoaderBytes) {
        PackageInfo pi = parseApk(patched);
        if (pi == null) return "output apk unreadable";
        if (!expectedPackage.equals(pi.packageName)) {
            return "package mismatch: " + pi.packageName;
        }
        List<String> missing = new ArrayList<>();
        int count = 0;
        try (ZipFile zip = new ZipFile(patched)) {
            ZipEntry origin = zip.getEntry(Constants.ORIGINAL_APK_ASSET_PATH);
            if (origin == null || origin.getSize() <= 0) {
                missing.add(Constants.ORIGINAL_APK_ASSET_PATH);
            }
            ZipEntry loader = zip.getEntry(Constants.LOADER_DEX_ASSET_PATH);
            if (loader == null || loader.getSize() <= 0) {
                missing.add(Constants.LOADER_DEX_ASSET_PATH);
            }
            ZipEntry metaLoader = zip.getEntry(Constants.META_LOADER_DEX_ASSET_PATH);
            boolean namedMetaLoaderOk = metaLoader != null && metaLoader.getSize() > 0;
            ZipEntry rootDex = zip.getEntry(META_LOADER_OUTPUT_ENTRY);
            boolean rootMetaLoaderOk = rootDex != null && metaLoaderBytes > 0
                    && rootDex.getSize() == metaLoaderBytes;
            log("verify metaloader namedBytes="
                    + (metaLoader == null ? -1 : metaLoader.getSize())
                    + " rootClassesDexBytes=" + (rootDex == null ? -1 : rootDex.getSize())
                    + " expectedBytes=" + metaLoaderBytes
                    + " accepted=" + (namedMetaLoaderOk || rootMetaLoaderOk));
            if (!namedMetaLoaderOk && !rootMetaLoaderOk) {
                if (rootDex != null && metaLoaderBytes > 0) {
                    missing.add(META_LOADER_OUTPUT_ENTRY + "(size=" + rootDex.getSize()
                            + "!=" + metaLoaderBytes + ")");
                } else {
                    missing.add(Constants.META_LOADER_DEX_ASSET_PATH);
                }
            }
            if (zip.getEntry(Constants.CONFIG_ASSET_PATH) == null) {
                missing.add(Constants.CONFIG_ASSET_PATH);
            }
            if (zip.getEntry("AndroidManifest.xml") == null) {
                missing.add("AndroidManifest.xml");
            }
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                entries.nextElement();
                count++;
            }
        } catch (IOException e) {
            logError("verify could not open output zip", e);
            return "output zip unreadable: " + firstLine(e.getMessage());
        }
        log("verify entries=" + count + " missing=" + missing);
        if (count < 3) missing.add("entries=" + count);
        if (missing.isEmpty()) return null;
        return "missing " + missing + " entries=" + count;
    }

    /**
     * Reopens the written bundle. Returns null when it carries the same number
     * of entries as the picked bundle and every apk entry survived (patched
     * base and re-packed splits included), otherwise a short technical reason.
     * Entry contents are not re-read here; the patched base already passed
     * {@link #verifyResult} before repacking.
     */
    private String verifyBundle(File bundle, PatchInputInspector.Inspection source) {
        List<String> names;
        try {
            names = PatchInputInspector.entryNames(bundle);
        } catch (IOException e) {
            logError("bundle verify could not open output zip", e);
            return "output bundle unreadable: " + firstLine(e.getMessage());
        }
        if (names.size() != source.entryCount) {
            return "bundle entries=" + names.size() + " expected=" + source.entryCount;
        }
        for (String apkEntry : source.apkEntries) {
            if (!names.contains(apkEntry)) return "bundle missing " + apkEntry;
        }
        log("bundle verify entries=" + names.size()
                + " apkEntries=" + source.apkEntries);
        return null;
    }

    /**
     * Stages one bundled resource from this app's assets into the cache folder
     * (via a .tmp file + rename, so a half-written file is never used). Skips the
     * copy when a same-size file is already staged.
     */
    private File extractAsset(File assetsDir, String resourcePath) throws IOException {
        String assetPath = resourcePath.substring("assets/".length());
        File dest = new File(assetsDir, assetPath);
        long expected = -1;
        try (AssetFileDescriptor afd = context.getAssets().openFd(assetPath)) {
            expected = afd.getLength();
        } catch (IOException ignored) {
            // Compressed assets have no fd; the copy below still verifies by size.
        }
        if (dest.isFile() && expected >= 0 && dest.length() == expected) return dest;
        File parent = dest.getParentFile();
        if (parent != null) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(parent, dest.getName() + ".tmp");
        try (InputStream in = context.getAssets().open(assetPath);
             OutputStream out = new FileOutputStream(tmp)) {
            byte[] buffer = new byte[COPY_BUFFER];
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (cancelled.get()) throw new PatchCancelled();
                out.write(buffer, 0, read);
            }
        }
        if (!tmp.renameTo(dest)) {
            throw new IOException("could not stage asset " + resourcePath);
        }
        log("staged " + resourcePath + " bytes=" + dest.length());
        return dest;
    }

    /**
     * Ensures a BouncyCastle provider is registered before the library loads
     * the signing key. The library never registers one itself, and some
     * platforms have no BKS/UBER engine until this provider is present.
     * Where the platform already ships a provider of the same name this is
     * a no-op (insert returns -1); the pre-flight load in
     * {@link #prepareKeystoreFile} is the real gate either way.
     */
    private void ensureBouncyCastleProvider() {
        try {
            int at = Security.insertProviderAt(new BouncyCastleProvider(), 1);
            log("BouncyCastle provider insertAt1 result=" + at);
        } catch (Throwable e) {
            logError("BouncyCastle provider registration skipped", e);
        }
    }

    /**
     * Picks the bundled form of the built-in signing key whose format matches
     * the keystore type the library will ask for: its loader opens the file
     * with {@code KeyStore.getInstance(KeyStore.getDefaultType())} and has no
     * type or provider parameter (verified in the patcher jar bytecode).
     * That default differs by platform (PKCS12 on a desktop JDK, a
     * BouncyCastle family type on Android), and a BouncyCastle BKS engine
     * rejects a PKCS12 file with "Wrong version of key store" - so the
     * staged file must be in the runtime default type's format. All forms
     * carry the same key material, converted off-device. The key is the
     * patch library's public built-in key, shipped by design so anyone can
     * patch; it is not a private release key. Defaults (password/alias) are
     * the library's own built-in ones.
     */
    private static String keystoreResourceFor(String defaultType) {
        if ("PKCS12".equalsIgnoreCase(defaultType)) return KEYSTORE_P12_RESOURCE;
        if ("BouncyCastle".equalsIgnoreCase(defaultType)
                || "UBER".equalsIgnoreCase(defaultType)) return KEYSTORE_UBER_RESOURCE;
        return KEYSTORE_BKS_RESOURCE;
    }

    /**
     * Stages the signing key in the format the library's own load will use
     * on this platform, then verifies it with that exact call
     * ({@code KeyStore.getInstance(KeyStore.getDefaultType())}), so a file
     * the signer registration would reject fails here first, with the same
     * stack surfaced through the normal failure path.
     */
    private File prepareKeystoreFile(File assetsDir) throws IOException {
        String defaultType = KeyStore.getDefaultType();
        String resource = keystoreResourceFor(defaultType);
        File staged = extractAsset(assetsDir, resource);
        char[] password = "123456".toCharArray();
        try {
            KeyStore check = KeyStore.getInstance(defaultType);
            try (InputStream in = new java.io.FileInputStream(staged)) {
                check.load(in, password);
            }
            if (!check.containsAlias("key0")) {
                throw new IOException("built-in keystore (type=" + defaultType
                        + ") has no key0 entry");
            }
            log("keystore staged type=" + defaultType
                    + " provider=" + check.getProvider().getName()
                    + " providerClass=" + check.getProvider().getClass().getName()
                    + " resource=" + resource + " bytes=" + staged.length()
                    + " aliasPresent=true");
        } catch (IOException e) {
            logError("staged keystore failed to load type="
                    + defaultType + " resource=" + resource, e);
            throw e;
        } catch (Exception e) {
            logError("staged keystore failed to load type="
                    + defaultType + " resource=" + resource, e);
            throw new IOException("staged keystore failed to load (type="
                    + defaultType + ")", e);
        }
        return staged;
    }

    /**
     * The library loads the loader dexes and native libs from its own
     * classloader, with no file-based alternative. Probe each resource here so a
     * missing one fails fast (before any corrupt output exists) and is named in
     * the log and the UI detail. public.xml is probe-only: the library treats a
     * missing one as "no attribute ids", so it must not block the patch.
     */
    private void probeClasspathResources() throws IOException {
        ClassLoader classLoader = ApkPatcher.class.getClassLoader();
        for (String resource : LOADER_RESOURCE_PATHS) {
            boolean found = false;
            if (classLoader != null) {
                try (InputStream in = classLoader.getResourceAsStream(resource)) {
                    found = in != null;
                } catch (IOException ignored) {
                    found = false;
                }
            }
            log("classpath " + resource + ": " + (found ? "found" : "MISSING"));
            if (!found) throw new IOException("missing classpath resource " + resource);
        }
        boolean publicXml = false;
        if (classLoader != null) {
            try (InputStream in = classLoader.getResourceAsStream(PUBLIC_XML_RESOURCE)) {
                publicXml = in != null;
            } catch (IOException ignored) {
                publicXml = false;
            }
        }
        log("classpath " + PUBLIC_XML_RESOURCE + ": "
                + (publicXml ? "found" : "MISSING"));
    }

    private void copyUriToFile(Uri uri, File dest) throws IOException {
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("openInputStream returned null");
        long copied = 0;
        long declared = declaredSize(uri);
        int shown = -1;
        try (InputStream src = in; OutputStream out = new java.io.FileOutputStream(dest)) {
            byte[] buffer = new byte[COPY_BUFFER];
            int read;
            while ((read = src.read(buffer)) != -1) {
                if (cancelled.get()) throw new PatchCancelled();
                out.write(buffer, 0, read);
                copied += read;
                // A percentage only when the file's app says how big it is.
                int percent = declared > 0 ? (int) Math.min(100, copied * 100 / declared) : -1;
                if (percent != shown) {
                    shown = percent;
                    step(PatchSteps.Step.COPY, null, percent);
                }
            }
        }
        log("copied bytes=" + copied + " declared=" + declared);
        if (declared > 0 && declared != copied) {
            throw new IOException("the copy is incomplete: " + copied + " of " + declared + " bytes");
        }
    }

    /** The size the file's app reports, or -1 when it doesn't say. */
    private long declaredSize(Uri uri) {
        try (android.database.Cursor c = context.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (RuntimeException ignored) {
            // Some file apps don't answer; the copy is still checked while unpacking.
        }
        return -1;
    }

    private int rejectionRes(PatchTargetValidator.Rejection rejection) {
        switch (rejection) {
            case ALREADY_PATCHED:
                return ps.reso.instaeclipse.R.string.patcher_err_already_patched;
            case CORRUPT_INPUT:
                return ps.reso.instaeclipse.R.string.patcher_err_corrupt;
            case UNSUPPORTED_PACKAGE:
                return ps.reso.instaeclipse.R.string.patcher_err_package;
            case MISSING_PACKAGE:
                return ps.reso.instaeclipse.R.string.patcher_err_unreadable;
            case NOT_AN_APK:
            default:
                return ps.reso.instaeclipse.R.string.patcher_err_not_apk;
        }
    }

    private int stageRes(Logger.Stage stage) {
        switch (stage) {
            case READING:
                return ps.reso.instaeclipse.R.string.patcher_stage_reading;
            case SIGNING:
                return ps.reso.instaeclipse.R.string.patcher_stage_signing;
            case REWRITING:
                return ps.reso.instaeclipse.R.string.patcher_stage_rewriting;
            case INJECTING:
                return ps.reso.instaeclipse.R.string.patcher_stage_injecting;
            case EMBEDDING:
                return ps.reso.instaeclipse.R.string.patcher_stage_embedding;
            case WRITING:
                return ps.reso.instaeclipse.R.string.patcher_stage_writing;
            case PACKING_SPLIT:
                return ps.reso.instaeclipse.R.string.patcher_stage_packing;
            case DONE:
            default:
                return ps.reso.instaeclipse.R.string.patcher_stage_done;
        }
    }

    private void postFailure(int statusRes) {
        postFailure(statusRes, null);
    }

    private void postFailure(int statusRes, String detail) {
        main.post(() -> listener.onFailure(statusRes, detail));
    }

    private void postCancelled() {
        main.post(listener::onCancelled);
    }

    private static final class PatchCancelled extends RuntimeException { }
}
