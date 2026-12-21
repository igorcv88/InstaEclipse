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
    private TextView chip;
    private long generation;
    private long open = -1;
    private long revision = -1;
    private boolean expanded;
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
        expanded = false;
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
            expanded = false;
            retries = 0;
            UnsentMarkerHook.refreshVisible();
        }
        detach();
        open = scope.openId;
        revision = version;
        long ticket = ++generation;
        UnsentLog.READS.execute(() -> {
            java.util.List<UnsentLog.Entry> rows;
            try { rows = UnsentLog.page(scope.accountId, scope.threadId, Long.MAX_VALUE, 4); }
            catch (RuntimeException failed) {
                activity.runOnUiThread(() -> { if (ticket == generation) retry(activity, header, showAll); });
                return;
            }
            ps.reso.instaeclipse.utils.log.ModuleLog.line("(IE|HistoryPage) state=" + (rows.isEmpty() ? "empty" : "ready"));
            if (rows.isEmpty()) return;
            activity.runOnUiThread(() -> {
                if (ticket != generation || activity.isDestroyed() || activity.isFinishing()
                        || !root.isAttachedToWindow() || !header.isShown()
                        || !FeatureFlags.keepUnsentInChat || !FeatureFlags.keepUnsentMessages) return;
                try {
                    if (!CurrentConversation.stillOpen(activity, scope)) { clear(); retry(activity, header, showAll); return; }
                    StringBuilder details = new StringBuilder();
                    for (int i = 0; i < Math.min(3, rows.size()); i++) {
                        String body = rows.get(i).text;
                        details.append(body.substring(0, Math.min(70, body.length())).replace('\n',' ')).append('\n');
                    }
                    boolean pt = "pt".equals(java.util.Locale.getDefault().getLanguage());
                    String title = pt ? "Histórico local" : "Local history";
                    String full = details.append(pt ? "Ver histórico  ›" : "View history  ›").toString();
                    float dp = root.getResources().getDisplayMetrics().density;
                    TextView label = new TextView(activity);
                    label.setTextColor(Color.WHITE);
                    label.setTextSize(13);
                    label.setMaxLines(5);
                    label.setMaxWidth(Math.max(1, root.getWidth() * 3 / 4));
                    label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    label.setPadding((int)(14*dp),(int)(9*dp),(int)(14*dp),(int)(9*dp));
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xed24252b);
                    bg.setCornerRadius(18*dp);
                    label.setBackground(bg);
                    label.setElevation(6*dp);
                    label.setText(expanded ? full : title);
                    label.setOnClickListener(v -> {
                        if (ticket != generation || !CurrentConversation.stillOpen(activity, scope)) { clear(); return; }
                        if (expanded) showAll.run();
                        expanded = !expanded;
                        label.setText(expanded ? full : title);
                    });
                    label.setOnLongClickListener(v -> { detach(); return true; });
                    int[] h = new int[2], r = new int[2];
                    header.getLocationInWindow(h);
                    root.getLocationInWindow(r);
                    FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2,-2,Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                    params.topMargin = Math.max(0, h[1] - r[1] + header.getHeight() + (int)(4*dp));
                    root.addView(label, params);
                    chip = label;
                    retries = 0;
                } catch (RuntimeException unavailable) { clear(); }
            });
        });
    }
}
