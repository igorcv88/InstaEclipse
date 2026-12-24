package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.CircularProgressIndicator;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.kit.Ui;

/**
 * The Patch page's checklist: one line per step with its state (waiting, running, done, failed,
 * stopped). A running step shows a spinner, with a number only when its progress is real. A failed
 * step is open with the reason in plain words; tapping it closes and opens it again.
 */
final class PatchChecklist extends LinearLayout {
    private final Item[] items = new Item[PatchSteps.Step.values().length];

    PatchChecklist(@NonNull Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
        int p = Ui.dp(ctx, 8);
        setPadding(0, p, 0, p);
        for (PatchSteps.Step s : PatchSteps.Step.values()) {
            Item item = new Item(ctx, PatchFlow.stepName(s));
            items[s.ordinal()] = item;
            addView(item, Ui.matchWrap());
        }
    }

    void show(@NonNull PatchSteps steps) {
        for (PatchSteps.Step s : PatchSteps.Step.values()) {
            items[s.ordinal()].show(steps.state(s), steps.detail(s), steps.percent(s));
        }
    }

    private static final class Item extends LinearLayout {
        private final ImageView icon;
        private final CircularProgressIndicator spinner;
        private final TextView title, detail, end;
        private final String name;
        private PatchSteps.State state;
        /** The user closed the failed step's reason. */
        private boolean closed;

        Item(Context ctx, int nameRes) {
            super(ctx);
            name = ctx.getString(nameRes);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(Ui.dp(ctx, 48));
            setPaddingRelative(Ui.dp(ctx, 16), Ui.dp(ctx, 6), Ui.dp(ctx, 16), Ui.dp(ctx, 6));

            FrameLayout lead = new FrameLayout(ctx);
            icon = new ImageView(ctx);
            lead.addView(icon, new FrameLayout.LayoutParams(Ui.dp(ctx, 24), Ui.dp(ctx, 24), Gravity.CENTER));
            spinner = new CircularProgressIndicator(ctx);
            spinner.setIndicatorSize(Ui.dp(ctx, 20));
            spinner.setTrackThickness(Ui.dp(ctx, 2));
            spinner.setVisibility(GONE);
            lead.addView(spinner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            LayoutParams llp = new LayoutParams(Ui.dp(ctx, 24), Ui.dp(ctx, 24));
            llp.setMarginEnd(Ui.dp(ctx, 16));
            addView(lead, llp);

            LinearLayout texts = new LinearLayout(ctx);
            texts.setOrientation(VERTICAL);
            title = Ui.text(ctx, R.style.TextAppearance_IE_M3_Row, name);
            texts.addView(title, Ui.matchWrap());
            detail = Ui.text(ctx, R.style.TextAppearance_IE_M3_Support, "");
            detail.setVisibility(GONE);
            texts.addView(detail, Ui.matchWrap());
            addView(texts, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            end = Ui.text(ctx, R.style.TextAppearance_IE_M3_Support, "");
            end.setVisibility(GONE);
            LayoutParams elp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.setMarginStart(Ui.dp(ctx, 12));
            addView(end, elp);

            setOnClickListener(v -> {
                if (state != PatchSteps.State.FAILED) return;
                closed = !closed;
                detail.setVisibility(closed ? GONE : VISIBLE);
            });
            setClickable(false);
        }

        void show(PatchSteps.State s, String why, int percent) {
            if (s != state) closed = false;
            state = s;
            setVisibility(s == PatchSteps.State.SKIPPED ? GONE : VISIBLE);
            if (s == PatchSteps.State.SKIPPED) return;
            Context ctx = getContext();
            int primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
            int muted = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant);
            int error = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError);
            int onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface);
            boolean running = s == PatchSteps.State.RUNNING;
            spinner.setVisibility(running ? VISIBLE : GONE);
            icon.setVisibility(running ? GONE : VISIBLE);
            if (running) {
                boolean known = percent >= 0;
                if (spinner.isIndeterminate() == known) {
                    // The indicator refuses to change mode while it is shown.
                    spinner.setVisibility(GONE);
                    spinner.setIndeterminate(!known);
                    spinner.setVisibility(VISIBLE);
                }
                if (known) spinner.setProgressCompat(percent, true);
            }
            int stateText;
            switch (s) {
                case DONE:
                    icon.setImageResource(R.drawable.m3_check);
                    icon.setImageTintList(ColorStateList.valueOf(primary));
                    stateText = R.string.patch_check_done;
                    break;
                case FAILED:
                    icon.setImageResource(R.drawable.m3_warn);
                    icon.setImageTintList(ColorStateList.valueOf(error));
                    stateText = R.string.patch_check_failed;
                    break;
                case STOPPED:
                    icon.setImageResource(R.drawable.m3_close);
                    icon.setImageTintList(ColorStateList.valueOf(muted));
                    stateText = R.string.patch_check_stopped;
                    break;
                case RUNNING:
                    stateText = R.string.patch_check_running;
                    break;
                default:
                    icon.setImageResource(R.drawable.m3_circle);
                    icon.setImageTintList(ColorStateList.valueOf(muted));
                    stateText = R.string.patch_check_waiting;
            }
            title.setTextColor(s == PatchSteps.State.WAITING ? muted : s == PatchSteps.State.FAILED ? error : onSurface);
            boolean hasWhy = why != null && !why.isEmpty();
            detail.setText(hasWhy ? why : "");
            detail.setVisibility(hasWhy && !(s == PatchSteps.State.FAILED && closed) ? VISIBLE : GONE);
            end.setVisibility(running && percent >= 0 ? VISIBLE : GONE);
            if (running && percent >= 0) end.setText(ctx.getString(R.string.patch_percent, percent));
            setClickable(s == PatchSteps.State.FAILED && hasWhy);
            setFocusable(true);
            String said = ctx.getString(stateText);
            setContentDescription(name + ", " + said + (running && percent >= 0 ? ", " + ctx.getString(R.string.patch_percent, percent) : "")
                    + (hasWhy ? ". " + why : ""));
        }
    }
}
