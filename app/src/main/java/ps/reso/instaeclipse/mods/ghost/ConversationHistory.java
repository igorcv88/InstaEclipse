package ps.reso.instaeclipse.mods.ghost;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.ghost.UnsentLog;

/** Local entries live outside the host adapter and survive native page replacement. */
final class ConversationHistory {
    private View chip;
    private long generation;
    private long open = -1;
    private long revision = -1;
    private long before = Long.MAX_VALUE;
    private boolean queued;
    private int retries;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    private void retry(Activity activity, View header, Runnable showAll) {
        if (retries >= 3) return;
        long ticket = generation;
        main.postDelayed(() -> {
            if (ticket == generation && header.isAttachedToWindow() && header.isShown()
                    && !activity.isDestroyed() && !activity.isFinishing()) {
                revision = -1;
                schedule(activity, header, showAll);
            }
        }, 250L << retries++);
    }

    void clear() {
        generation++;
        open = revision = -1;
        before = Long.MAX_VALUE;
        detach();
    }

    private void detach() {
        if (chip != null && chip.getParent() instanceof FrameLayout parent) parent.removeView(chip);
        chip = null;
    }

    void schedule(Activity activity, View header, Runnable showAll) {
        if (!FeatureFlags.keepUnsentMessages || !FeatureFlags.keepUnsentInChat) { clear(); return; }
        if (queued) return;
        queued = true;
        long ticket = generation;
        main.post(() -> {
            queued = false;
            if (ticket != generation) return;
            if (!header.isAttachedToWindow() || !header.isShown() || activity.isDestroyed()
                    || activity.isFinishing()) { clear(); return; }
            try { bind(activity, header, showAll); }
            catch (RuntimeException unavailable) { clear(); }
        });
    }

    private void bind(Activity activity, View header, Runnable showAll) {
        CurrentConversation.Snapshot scope = CurrentConversation.resolve(activity);
        if (scope == null || !(activity.findViewById(android.R.id.content) instanceof FrameLayout root)) {
            clear();
            retry(activity, header, showAll);
            return;
        }
        long version = UnsentLog.revision();
        if (open == scope.openId && revision == version
                && (chip == null || chip.getParent() == root)) return;
        if (open != scope.openId) {
            before = Long.MAX_VALUE;
            retries = 0;
            UnsentMarkerHook.refreshVisible();
        }
        detach();
        open = scope.openId;
        revision = version;
        long ticket = ++generation;
        long cursor = before;
        UnsentLog.READS.execute(() -> {
            java.util.List<UnsentLog.Entry> rows;
            try { rows = UnsentLog.page(scope.accountId, scope.threadId, cursor, 21); }
            catch (RuntimeException failed) {
                activity.runOnUiThread(() -> { if (ticket == generation) retry(activity, header, showAll); });
                return;
            }
            ps.reso.instaeclipse.utils.log.ModuleLog.line("(IE|HistoryPage) state=" + (rows.isEmpty() ? "empty" : "ready"));
            if (rows.isEmpty()) {
                if (cursor != Long.MAX_VALUE) main.post(() -> {
                    if (generation == ticket) navigate(activity, header, showAll, Long.MAX_VALUE);
                });
                return;
            }
            activity.runOnUiThread(() -> {
                if (ticket != generation || activity.isDestroyed() || activity.isFinishing()
                        || !root.isAttachedToWindow() || !header.isShown()
                        || !FeatureFlags.keepUnsentInChat || !FeatureFlags.keepUnsentMessages) return;
                try {
                    if (!CurrentConversation.stillOpen(activity, scope)) { clear(); retry(activity, header, showAll); return; }
                    float dp = root.getResources().getDisplayMetrics().density;
                    boolean pt = "pt".equals(java.util.Locale.getDefault().getLanguage());
                    android.widget.HorizontalScrollView strip = new android.widget.HorizontalScrollView(activity);
                    strip.setHorizontalScrollBarEnabled(false);
                    android.widget.LinearLayout line = new android.widget.LinearLayout(activity);
                    line.setGravity(Gravity.CENTER_VERTICAL);
                    strip.addView(line);
                    java.text.DateFormat date = android.text.format.DateFormat.getTimeFormat(activity);
                    if (cursor != Long.MAX_VALUE) {
                        line.addView(card(activity, pt ? "Mais recentes" : "Newest", dp,
                                () -> navigate(activity, header, showAll, Long.MAX_VALUE)));
                    }
                    for (int i = 0; i < Math.min(20, rows.size()); i++) {
                        UnsentLog.Entry entry = rows.get(i);
                        String body = entry.text.replace('\n', ' ').replace('\r', ' ');
                        String prefix = "⊘ Unsent  ·  " + date.format(new java.util.Date(entry.time));
                        TextView bubble = card(activity, prefix + "\n" + body, dp, () -> {
                            if (ticket == generation && CurrentConversation.stillOpen(activity, scope)) showAll.run();
                        });
                        bubble.setOnLongClickListener(v -> { detach(); return true; });
                        line.addView(bubble);
                    }
                    if (rows.size() > 20) {
                        line.addView(card(activity, pt ? "Mais antigas" : "Older", dp, () -> {
                            if (generation == ticket && CurrentConversation.stillOpen(activity, scope))
                                navigate(activity, header, showAll, rows.get(19).cursor());
                        }));
                    }
                    strip.setElevation(6 * dp);
                    strip.setPadding((int)(8*dp),0,(int)(8*dp),0);
                    int[] h = new int[2], r = new int[2];
                    header.getLocationInWindow(h);
                    root.getLocationInWindow(r);
                    FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1,-2,Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                    params.topMargin = Math.max(0, h[1] - r[1] + header.getHeight() + (int)(4*dp));
                    root.addView(strip, params);
                    chip = strip;
                    retries = 0;
                } catch (RuntimeException unavailable) { clear(); }
            });
        });
    }

    private void navigate(Activity a, View header, Runnable showAll, long cursor) {
        before = cursor;
        revision = -1;
        schedule(a, header, showAll);
    }

    private static TextView card(Activity activity, String text, float dp, Runnable action) {
        TextView label = new TextView(activity);
        label.setTextColor(Color.WHITE);
        label.setTextSize(13);
        label.setMaxLines(2);
        label.setMaxWidth((int)(205*dp));
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setPadding((int)(12*dp),(int)(6*dp),(int)(12*dp),(int)(6*dp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xf224252b);
        bg.setCornerRadius(15*dp);
        label.setBackground(bg);
        label.setText(text);
        android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams(-2,-2);
        params.setMarginEnd((int)(6*dp));
        label.setLayoutParams(params);
        label.setOnClickListener(v -> action.run());
        return label;
    }
}
