package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Finds the parts of Instagram's call screens that {@link GlassCallHook} puts glass on. Kept
 * apart so the finding rules can change per Instagram version without touching the drawing.
 *
 * <p>IG 460 ({@code RtcCallActivity}, {@code call_root}): {@code bottom_controls_tray} is the
 * control bar (camera, mic, speaker, end), {@code top_controls_tray} the header buttons
 * (minimise, call details), {@code videocall_title} / {@code videocall_call_message} the name
 * and status. Screens without known ids (incoming call, "No one joined" with Close / Call again)
 * go by shape and place: round-ish clickable controls in the bottom or top part of the window.
 */
final class CallScan {
    private CallScan() {}

    private static final int MAX_DEPTH = 40;
    private static boolean idsResolved, loggedPill;
    private static int bottomTrayId, topTrayId, sidebarId, sidebarIconId, callAgainId, titleId, messageId, gridId, effectsId;
    private static boolean loggedPip;
    private static int walkLogs, lastVisited;
    private static int[] pillIds = new int[0];

    @SuppressLint("DiscouragedApi")
    private static void ensureIds(View root) {
        if (idsResolved) return;
        Resources res = root.getResources();
        String pkg = root.getContext().getPackageName();
        bottomTrayId = res.getIdentifier("bottom_controls_tray", "id", pkg);
        topTrayId = res.getIdentifier("top_controls_tray", "id", pkg);
        sidebarId = res.getIdentifier("sidebar_controls", "id", pkg);
        sidebarIconId = res.getIdentifier("sidebar_icon", "id", pkg);
        callAgainId = res.getIdentifier("call_again_controls", "id", pkg);
        titleId = res.getIdentifier("videocall_title", "id", pkg);
        messageId = res.getIdentifier("videocall_call_message", "id", pkg);
        gridId = res.getIdentifier("call_participant_omni_grid", "id", pkg);
        effectsId = res.getIdentifier("default_effect_picker_container", "id", pkg);
        String[] pills = {"ongoing_call_notification_bar", "videocall_minimized_container",
                "minimized_call_view", "videocall_minimized_view"};
        int[] ids = new int[pills.length];
        int n = 0;
        for (String s : pills) {
            int id = res.getIdentifier(s, "id", pkg);
            if (id != 0) ids[n++] = id;
        }
        pillIds = java.util.Arrays.copyOf(ids, n);
        idsResolved = true;
    }

    static void scan(View root, boolean call, boolean pip) {
        if (!(root instanceof ViewGroup g) || root.getHeight() <= 0) return;
        ensureIds(root);
        if (!call) {
            for (int id : pillIds) {
                View p = root.findViewById(id);
                if (p != null && p.isShown() && p.getWidth() > 0) {
                    GlassCallHook.attach(p, GlassCallHook.Kind.PILL);
                    GlassCallHook.pillText(p, GlassCallHook.darkUi(p.getContext()));
                    if (!loggedPill) {
                        loggedPill = true;
                        ModuleLog.line(GlassCallHook.TAG + "minimised call pill: " + GlassCallHook.name(p));
                    }
                }
            }
            return;
        }
        float density = root.getResources().getDisplayMetrics().density;
        Ctx c = new Ctx(root, density);

        View bottom = bottomTrayId == 0 ? null : root.findViewById(bottomTrayId);
        if (bottom instanceof ViewGroup bg && bottom.isShown()) {
            GlassCallHook.attach(bottom, GlassCallHook.Kind.BAR);
            c.bars++;
            for (int i = 0; i < bg.getChildCount(); i++) {
                View b = bg.getChildAt(i);
                if (b.getVisibility() == View.VISIBLE && b.isClickable() && b.getWidth() > 0) {
                    GlassCallHook.attach(b, GlassCallHook.Kind.BUTTON);
                    c.buttons++;
                }
            }
        }
        if (pip) {
            scanPip(g, c);
            return;
        }
        View top = topTrayId == 0 ? null : root.findViewById(topTrayId);
        if (top instanceof ViewGroup tg && top.isShown()) {
            for (int i = 0; i < tg.getChildCount(); i++) {
                View b = tg.getChildAt(i);
                if (b.getVisibility() == View.VISIBLE && b.isClickable() && b.getWidth() > 0
                        && !(b instanceof TextView)) {
                    GlassCallHook.attach(b, GlassCallHook.Kind.DROP);
                    c.buttons++;
                }
            }
        }
        header(root, c);
        // Call ended ("No one joined"): Close and Call again.
        View again = callAgainId == 0 ? null : root.findViewById(callAgainId);
        if (again instanceof ViewGroup ag && again.isShown()) endButtons(ag, 0, c);

        // Everything else (incoming call, call ended): by shape and place.
        walk(g, 0f, 0f, 0, c);
        if (walkLogs < 3 && c.visited != lastVisited) {
            walkLogs++;
            lastVisited = c.visited;
            ModuleLog.line(GlassCallHook.TAG + "call screen: " + c.buttons + " buttons, "
                    + c.bars + " bars, " + c.headers + " headers (" + c.visited + " views)");
        }
    }

    /** The capsule behind the caller's name and the status line ("Ringing…", the call time). */
    private static void header(View root, Ctx c) {
        View title = titleId == 0 ? null : root.findViewById(titleId);
        View msg = messageId == 0 ? null : root.findViewById(messageId);
        View t = title != null && title.isShown() ? title : msg != null && msg.isShown() ? msg : null;
        if (t != null && t.getParent() instanceof ViewGroup hg) {
            GlassCallHook.attach(hg, GlassCallHook.Kind.HEADER);
            c.headers++;
        }
    }

    /**
     * The minimised call (picture-in-picture): the status line gets the capsule, and a small icon
     * shown on its own (the hang-up sign when the call ends) a glass drop.
     */
    private static void scanPip(ViewGroup root, Ctx c) {
        header(root, c);
        pipWalk(root, 0, c);
        if (!loggedPip) {
            loggedPip = true;
            ModuleLog.line(GlassCallHook.TAG + "minimised call (picture-in-picture): " + c.headers
                    + " status, " + c.buttons + " icons");
        }
    }

    private static void pipWalk(ViewGroup g, int depth, Ctx c) {
        if (depth > MAX_DEPTH) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch == null || ch.getVisibility() != View.VISIBLE || ch.getWidth() <= 0) continue;
            int id = ch.getId();
            if (id != View.NO_ID && (id == gridId || id == effectsId)) continue;
            if (ch instanceof android.widget.ImageView iv && iv.getDrawable() != null
                    && ch.getWidth() >= 16f * c.density && ch.getWidth() <= 72f * c.density
                    && Math.abs(ch.getWidth() - ch.getHeight()) <= ch.getWidth() * 0.25f) {
                GlassCallHook.attach(ch, GlassCallHook.Kind.DROP);
                c.buttons++;
            } else if (ch instanceof TextView tv && tv.getText() != null && tv.getText().length() > 0
                    && ch.getParent() instanceof ViewGroup pg && !GlassCallHook.has(pg)) {
                GlassCallHook.attach(pg, GlassCallHook.Kind.HEADER);
                c.headers++;
            } else if (ch instanceof ViewGroup cg) {
                pipWalk(cg, depth + 1, c);
            }
        }
    }

    private static final class Ctx {
        final View root;
        final float density;
        final int rootH;
        int buttons, bars, headers, visited;

        Ctx(View root, float density) {
            this.root = root;
            this.density = density;
            this.rootH = root.getHeight();
        }
    }

    private static void walk(ViewGroup g, float ox, float oy, int depth, Ctx c) {
        if (depth > MAX_DEPTH) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch == null || ch.getVisibility() != View.VISIBLE || ch.getWidth() <= 0 || ch.getHeight() <= 0) continue;
            c.visited++;
            int id = ch.getId();
            // People's video and the effects picker are never ours to cover.
            if (id != View.NO_ID && (id == gridId || id == effectsId || id == bottomTrayId || id == topTrayId)) continue;
            if (id != View.NO_ID && id == sidebarId && ch instanceof ViewGroup sg) {
                // The effects column at the side of a video call: a drop behind each button.
                sideButtons(sg, 0, c);
                continue;
            }
            float x = ox + ch.getLeft() + ch.getTranslationX();
            float y = oy + ch.getTop() + ch.getTranslationY();
            if (isButton(ch, y, c)) {
                View target = iconOf(ch, c);
                GlassCallHook.attach(target, GlassCallHook.Kind.BUTTON);
                c.buttons++;
            } else if (ch instanceof ViewGroup cg) {
                walk(cg, x - cg.getScrollX(), y - cg.getScrollY(), depth + 1, c);
            }
        }
    }

    private static void sideButtons(ViewGroup g, int depth, Ctx c) {
        if (depth > 4) return;
        for (int k = 0; k < g.getChildCount(); k++) {
            View b = g.getChildAt(k);
            if (b.getVisibility() != View.VISIBLE || b.getWidth() <= 0) continue;
            // Each effect button's icon (sidebar_icon); the buttons take taps without being clickable views.
            if (b.isClickable() || (sidebarIconId != 0 && b.getId() == sidebarIconId)) {
                GlassCallHook.attach(b, GlassCallHook.Kind.DROP);
                c.buttons++;
            } else if (b instanceof ViewGroup bg) {
                sideButtons(bg, depth + 1, c);
            }
        }
    }

    private static void endButtons(ViewGroup g, int depth, Ctx c) {
        if (depth > 4) return;
        for (int k = 0; k < g.getChildCount(); k++) {
            View b = g.getChildAt(k);
            if (b.getVisibility() != View.VISIBLE || b.getWidth() <= 0 || b instanceof TextView) continue;
            // Instagram takes these taps itself: the views aren't clickable, so go by the round icon.
            if (b.isClickable() || roundIcon(b, c)) {
                GlassCallHook.attach(iconOf(b, c), GlassCallHook.Kind.BUTTON);
                c.buttons++;
            } else if (b instanceof ViewGroup bg) {
                endButtons(bg, depth + 1, c);
            }
        }
    }

    /** A tall button with its label under it (Call again): the glass goes on its round icon. */
    private static View iconOf(View b, Ctx c) {
        if (!(b instanceof ViewGroup g) || b.getHeight() <= b.getWidth() * 1.25f) return b;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ic = g.getChildAt(i);
            if (ic instanceof TextView || ic.getVisibility() != View.VISIBLE) continue;
            int w = ic.getWidth(), h = ic.getHeight();
            if (w >= 32f * c.density && Math.abs(w - h) <= w * 0.2f) return ic;
        }
        return b;
    }

    /** A square icon image of button size (Instagram's call buttons take taps without being clickable). */
    private static boolean roundIcon(View v, Ctx c) {
        if (!(v instanceof android.widget.ImageView iv) || iv.getDrawable() == null) return false;
        int w = v.getWidth(), h = v.getHeight();
        return w >= 40f * c.density && w <= 96f * c.density && Math.abs(w - h) <= w * 0.15f;
    }

    private static boolean isButton(View v, float y, Ctx c) {
        if (v instanceof TextView) return false;
        // Not clickable: only a round icon in the bottom part (answer, decline), never up top
        // where the caller's picture is.
        if (!v.isClickable() && !(roundIcon(v, c) && y + v.getHeight() / 2f > c.rootH * 0.55f)) return false;
        int w = v.getWidth(), h = v.getHeight();
        float min = 32f * c.density, max = 110f * c.density;
        if (w < min || h < min || w > max || h > max) return false;
        if (w > h * 1.6f || h > w * 1.6f) return false;
        float cy = y + h / 2f;
        return cy > c.rootH * 0.55f || cy < c.rootH * 0.2f;
    }
}
