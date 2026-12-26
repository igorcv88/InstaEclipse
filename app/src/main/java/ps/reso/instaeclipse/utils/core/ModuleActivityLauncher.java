package ps.reso.instaeclipse.utils.core;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.mods.ui.UIHookManager;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Launches one of InstaEclipse's own Activities (e.g. LocationPickerActivity) from code
 * running inside Instagram's hooked process. Uses an authenticated one-shot capability for the private target Activity.
 */
public final class ModuleActivityLauncher {

    private ModuleActivityLauncher() {}

    public static boolean launch(Context context, String activityClassName, Bundle extras) {
        // The screen the action came from wins: profiles opened from a chat live in Instagram's
        // ModalActivity, which the main-activity tracker never sees, and the companion refuses
        // a launch from a screen that isn't showing.
        Activity activity = shownActivity(context);
        if (activity == null) activity = UIHookManager.getCurrentActivity();
        if (activity == null || activity.isFinishing()) {
            ModuleLog.line("(InstaEclipse | Launcher): no active Instagram activity");
            return false;
        }
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(CommonUtils.MY_PACKAGE_NAME, activityClassName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (extras != null) intent.putExtras(extras);
            return ps.reso.instaeclipse.utils.ipc.CompanionBridge.launchActivity(activity, intent);
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Launcher): failed " + activityClassName + " -> " + t.getMessage());
            return false;
        }
    }

    private static Activity shownActivity(Context context) {
        for (int depth = 0; context != null && depth < 12; depth++) {
            if (context instanceof Activity a) {
                if (a.isFinishing() || a.isDestroyed() || a.getWindow() == null) return null;
                return a.getWindow().getDecorView().getWindowVisibility() == android.view.View.VISIBLE ? a : null;
            }
            if (!(context instanceof android.content.ContextWrapper w)) return null;
            Context next = w.getBaseContext();
            if (next == context) return null;
            context = next;
        }
        return null;
    }
}
