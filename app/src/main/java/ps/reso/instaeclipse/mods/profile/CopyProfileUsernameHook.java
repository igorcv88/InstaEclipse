package ps.reso.instaeclipse.mods.profile;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import org.luckypray.dexkit.DexKitBridge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * Copy username (FeatureFlags.copyProfileUsername, status "CopyProfileUsername"): long-press the
 * username at the top of a profile (the profile action bar title) to copy it, with a short toast.
 *
 * <p>The top bar is a real view on IG 459/460: {@code com.instagram.profile.actionbar.ProfileActionBar}
 * (kept name, a FrameLayout) with one IgTextView field for the title (A0D on 459, A0C on 460; id
 * {@code action_bar_title}, the same view ProfileMenuHook reads the username from). No DexKit:
 * every constructor and every instance bind method of the bar ({@code A00(UserSession, Activity, ...)})
 * re-attaches our long-press listener after it runs, so a listener Instagram sets while binding
 * is wrapped, not lost. The listener reads the flag on each press, so toggling needs no restart;
 * when off it falls through to Instagram's own long-press (if any).
 */
public final class CopyProfileUsernameHook {

    private static final String TAG = "(InstaEclipse | CopyUsername) ";
    private static final String STATUS = "CopyProfileUsername";
    private static final String BAR = "com.instagram.profile.actionbar.ProfileActionBar";
    private static final String USERNAME_RE = "[A-Za-z0-9._]{1,30}";

    private static volatile boolean loggedAttach;
    private static volatile int titleId = -1;

    public void install(DexKitBridge bridge, ClassLoader cl, Context context) {
        try {
            Class<?> bar;
            try {
                bar = Class.forName(BAR, false, cl);
            } catch (ClassNotFoundException e) {
                ModuleLog.error(TAG + "❌ ProfileActionBar not found");
                FeatureStatusTracker.setMissing(STATUS, "the profile top bar was not found in this Instagram version");
                return;
            }
            XC_MethodHook after = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!FeatureFlags.copyProfileUsername) return;
                    if (param.thisObject instanceof View v) {
                        attach(v);
                        v.post(() -> attach(v));
                    }
                }
            };
            int n = XposedBridge.hookAllConstructors(bar, after).size();
            for (Method m : bar.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class) continue;
                Class<?>[] p = m.getParameterTypes();
                boolean bind = p.length >= 2 && "com.instagram.common.session.UserSession".equals(p[0].getName());
                if (!bind && !"setCollapsedTitleVisible".equals(m.getName())) continue;
                XposedBridge.hookMethod(m, after);
                n++;
            }
            FeatureStatusTracker.setHooked("CopyProfileUsername");
            ModuleLog.line(TAG + "✅ installed on " + BAR + " (" + n + " hooks)");
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
            FeatureStatusTracker.setBroken(STATUS, String.valueOf(t));
        }
    }

    private static void attach(View bar) {
        try {
            TextView title = titleOf(bar);
            if (title == null) return;
            View.OnLongClickListener current = currentLongClick(title);
            if (current instanceof CopyListener) return;
            title.setOnLongClickListener(new CopyListener(current));
            if (!loggedAttach) {
                loggedAttach = true;
                ModuleLog.line(TAG + "attached to profile title (previous listener=" + (current != null) + ")");
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ attach: " + t);
        }
    }

    /** The bar's title: its single TextView field, else the action_bar_title view inside it. */
    @SuppressLint("DiscouragedApi")
    private static TextView titleOf(View bar) {
        for (Class<?> c = bar.getClass(); c != null && c != View.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !TextView.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(bar);
                    if (v instanceof TextView tv) return tv;
                } catch (Throwable ignored) { }
            }
        }
        int id = titleId;
        if (id == -1) {
            try {
                id = bar.getResources().getIdentifier("action_bar_title", "id", bar.getContext().getPackageName());
                if (id == 0) id = bar.getResources().getIdentifier("action_bar_title", "id", "com.instagram.android");
            } catch (Throwable t) {
                id = 0;
            }
            titleId = id;
        }
        View v = id != 0 ? bar.findViewById(id) : null;
        return v instanceof TextView tv ? tv : null;
    }

    @SuppressLint("DiscouragedPrivateApi")
    private static View.OnLongClickListener currentLongClick(View v) {
        try {
            Field li = View.class.getDeclaredField("mListenerInfo");
            li.setAccessible(true);
            Object info = li.get(v);
            if (info == null) return null;
            Field l = info.getClass().getDeclaredField("mOnLongClickListener");
            l.setAccessible(true);
            return (View.OnLongClickListener) l.get(info);
        } catch (Throwable t) {
            return null;
        }
    }

    static String usernameOf(TextView tv) {
        CharSequence text = tv.getText();
        if (text == null) return null;
        String s = text.toString().trim();
        if (s.startsWith("@")) s = s.substring(1);
        if (s.matches(USERNAME_RE)) return s;
        // Verified badge / private lock may sit in the text as an image span character.
        if (s.contains(" ")) return null;
        String cleaned = s.replaceAll("[^A-Za-z0-9._]", "");
        return cleaned.matches(USERNAME_RE) ? cleaned : null;
    }

    private static final class CopyListener implements View.OnLongClickListener {
        private final View.OnLongClickListener previous;

        CopyListener(View.OnLongClickListener previous) {
            this.previous = previous;
        }

        @Override
        public boolean onLongClick(View v) {
            if (FeatureFlags.copyProfileUsername && v instanceof TextView tv) {
                String username = usernameOf(tv);
                if (username != null) {
                    try {
                        Context ctx = v.getContext();
                        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("username", username));
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                            IeToast.makeText(ctx, I18n.t(ctx, R.string.ig_toast_comment_copied) + " @" + username,
                                    Toast.LENGTH_SHORT).show();
                            return true;
                        }
                    } catch (Throwable t) {
                        ModuleLog.error(TAG + "⚠️ copy: " + t);
                    }
                }
            }
            return previous != null && previous.onLongClick(v);
        }
    }
}
