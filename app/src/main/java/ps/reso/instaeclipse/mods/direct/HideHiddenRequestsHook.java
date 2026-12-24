package ps.reso.instaeclipse.mods.direct;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import org.luckypray.dexkit.DexKitBridge;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedHelpers;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Hides the "Hidden requests" row at the top of the message requests list.
 *
 * <p>The row is its own layout, {@code pending_threads_spam_folder_row} (0x7f0e113f on both
 * 459.0.0.39.68 and 460.0.0.30.74), inflated with {@code LayoutInflater.inflate(id, parent, false)}
 * by its RecyclerView item definition (X.0U0b.A0a on 459, X.0N3s.A0h on 460). The inflated row is
 * set to GONE with zero height, since a GONE list item still keeps its slot otherwise. Rows that
 * are already on screen stay until the requests page is opened again.
 */
public final class HideHiddenRequestsHook {

    private static final String TAG = "(InstaEclipse | HiddenRequests): ";
    private static final String STATUS = "HideHiddenRequests";
    private static final String LAYOUT = "pending_threads_spam_folder_row";
    private static volatile int layoutId = -1;

    public void install(DexKitBridge bridge, ClassLoader cl, Context context) {
        try {
            if (context != null && resolve(context) == 0) {
                FeatureStatusTracker.setMissing(STATUS, "layout " + LAYOUT + " not in this Instagram");
                return;
            }
            XposedHelpers.findAndHookMethod(LayoutInflater.class, "inflate",
                    int.class, ViewGroup.class, boolean.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            JitGuard.tick(param.method);
                            if (!FeatureFlags.hideHiddenRequests) return;
                            if (!(param.getResult() instanceof View row)) return;
                            // attachToRoot returns the parent, not the row: leave that case alone.
                            if (Boolean.TRUE.equals(param.args[2]) && param.args[1] != null) return;
                            int id = layoutId;
                            if (id == -1) id = resolve(row.getContext());
                            if (id == 0 || !(param.args[0] instanceof Integer res) || res != id) return;
                            collapse(row);
                        }
                    });
            FeatureStatusTracker.setHooked("HideHiddenRequests");
            ModuleLog.line(TAG + "✅ Hooked LayoutInflater.inflate for " + LAYOUT);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
            FeatureStatusTracker.setMissing(STATUS, String.valueOf(t));
        }
    }

    @SuppressLint("DiscouragedApi")
    private static int resolve(Context ctx) {
        int id = layoutId;
        if (id != -1) return id;
        try {
            id = ctx.getResources().getIdentifier(LAYOUT, "layout", ctx.getPackageName());
        } catch (Throwable t) {
            id = 0;
        }
        if (id == 0) ModuleLog.line(TAG + "⚠️ layout " + LAYOUT + " not in this build");
        layoutId = id;
        return id;
    }

    private static void collapse(View row) {
        try {
            row.setVisibility(View.GONE);
            ViewGroup.LayoutParams lp = row.getLayoutParams();
            if (lp != null) {
                lp.height = 0;
                row.setLayoutParams(lp);
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ collapse: " + t);
        }
    }
}
