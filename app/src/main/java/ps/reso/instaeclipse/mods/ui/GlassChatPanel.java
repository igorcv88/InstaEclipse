package ps.reso.instaeclipse.mods.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.Consumer;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.i18n.I18n;

/**
 * The "Glass messages look" panel, shared by the app and the in-Instagram menu: a live preview of
 * a small chat (header, both bubbles, a quoted reply, a reaction and the message bar) drawn with the
 * same blur, clamp and contrast rules as {@link GlassBubbleHook}, a blur strength slider and the
 * tint choice (follow theme, or one custom colour).
 */
public final class GlassChatPanel {

    /** The values the panel edits. */
    public static final class State {
        public int blur;
        public boolean custom;
        public int color;

        public State(int blur, boolean custom, int color) {
            this.blur = blur;
            this.custom = custom;
            this.color = color | 0xFF000000;
        }
    }

    /** Colours of the surrounding sheet: text, muted text, field fill, accent. */
    public static final class Palette {
        final int text, sub, field, accent;
        final boolean dark;

        public Palette(int text, int sub, int field, int accent, boolean dark) {
            this.text = text;
            this.sub = sub;
            this.field = field;
            this.accent = accent;
            this.dark = dark;
        }
    }

    static final int[] COLORS = {
            0xFF7B4DFF, 0xFF3797F0, 0xFF00A37A, 0xFFE0457B, 0xFFFF8A3D, 0xFF9A3D58, 0xFF5E5CE6, 0xFF1C1C1E};

    private final Context ctx;
    private final Palette p;
    private final State s;
    private final Consumer<State> onChange;
    private final float density;
    private final LinearLayout root;
    private final Preview preview;
    private final TextView blurLabel;
    private final TextView[] segments = new TextView[2];
    private final LinearLayout dots;

    public static View build(Context ctx, State current, Palette palette, Consumer<State> onChange) {
        return new GlassChatPanel(ctx, current, palette, onChange).root;
    }

    private GlassChatPanel(Context ctx, State current, Palette palette, Consumer<State> onChange) {
        this.ctx = ctx;
        this.p = palette;
        this.s = current;
        this.onChange = onChange;
        density = ctx.getResources().getDisplayMetrics().density;

        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);

        preview = new Preview(ctx);
        preview.setContentDescription(I18n.t(ctx, R.string.ig_glass_chat_preview_title));
        root.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));

        blurLabel = label();
        root.addView(blurLabel, matchWrap(16));
        SeekBar bar = new SeekBar(ctx);
        bar.setMax(100);
        bar.setProgress(s.blur);
        bar.setProgressTintList(ColorStateList.valueOf(p.accent));
        bar.setThumbTintList(ColorStateList.valueOf(p.accent));
        bar.setMinimumHeight(dp(48));
        bar.setContentDescription(I18n.t(ctx, R.string.ig_glass_chat_blur));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                s.blur = v;
                changed();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        root.addView(bar, matchWrap(0));

        TextView tintLabel = label();
        tintLabel.setText(I18n.t(ctx, R.string.ig_glass_chat_tint));
        root.addView(tintLabel, matchWrap(12));

        LinearLayout seg = new LinearLayout(ctx);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        seg.setBackground(round(p.field, 24));
        int[] labels = {R.string.ig_glass_chat_tint_theme, R.string.ig_glass_chat_tint_custom};
        for (int i = 0; i < 2; i++) {
            final boolean custom = i == 1;
            TextView t = new TextView(ctx);
            t.setText(I18n.t(ctx, labels[i]));
            t.setGravity(Gravity.CENTER);
            t.setTextSize(13.5f);
            t.setMaxLines(2);
            t.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            t.setMinHeight(dp(44));
            t.setPadding(dp(8), dp(10), dp(8), dp(10));
            t.setOnClickListener(v -> {
                s.custom = custom;
                changed();
            });
            seg.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            segments[i] = t;
        }
        root.addView(seg, matchWrap(8));

        dots = new LinearLayout(ctx);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        for (int c : COLORS) {
            Dot d = new Dot(ctx, c);
            d.setContentDescription(String.format("#%06X", c & 0xFFFFFF));
            d.setOnClickListener(v -> {
                s.custom = true;
                s.color = c;
                changed();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1f);
            lp.setMargins(dp(2), dp(6), dp(2), dp(6));
            dots.addView(d, lp);
        }
        root.addView(dots, matchWrap(6));

        TextView note = new TextView(ctx);
        note.setText(I18n.t(ctx, R.string.ig_glass_chat_readable));
        note.setTextColor(p.sub);
        note.setTextSize(13f);
        root.addView(note, matchWrap(10));

        refresh();
    }

    private void changed() {
        refresh();
        if (onChange != null) onChange.accept(s);
    }

    private void refresh() {
        blurLabel.setText(I18n.t(ctx, R.string.ig_glass_chat_blur) + "  ·  " + s.blur);
        for (int i = 0; i < 2; i++) {
            boolean on = (i == 1) == s.custom;
            segments[i].setBackground(on ? round(p.accent, 20) : null);
            segments[i].setTextColor(on ? (GlassBubbleHook.luminance(p.accent) > 0.4 ? Color.BLACK : Color.WHITE) : p.text);
            segments[i].setSelected(on);
        }
        for (int i = 0; i < dots.getChildCount(); i++) {
            Dot d = (Dot) dots.getChildAt(i);
            boolean sel = s.custom && (s.color | 0xFF000000) == d.color;
            d.ring = sel ? p.text : (p.sub & 0x55FFFFFF);
            d.ringWidth = dp(sel ? 3 : 1);
            d.setSelected(sel);
            d.invalidate();
            d.setAlpha(s.custom ? 1f : 0.45f);
        }
        preview.invalidate();
    }

    private TextView label() {
        TextView t = new TextView(ctx);
        t.setTextColor(p.text);
        t.setTextSize(14f);
        t.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD));
        return t;
    }

    private LinearLayout.LayoutParams matchWrap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    /** A small chat over a colourful wallpaper, every part drawn as glass messages draw it. */
    private final class Preview extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF r = new RectF();
        private RenderNode wall, blurred;
        private int builtW, builtH, builtBlur = -1;

        Preview(Context c) {
            super(c);
            rim.setStyle(Paint.Style.STROKE);
            text.setTextSize(13.5f * density);
            setClipToOutline(true);
            setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(24));
                }
            });
        }

        private void paintWall(Canvas c, int w, int h) {
            Paint bg = new Paint();
            bg.setShader(new LinearGradient(0, 0, w, h,
                    p.dark ? new int[]{0xFF1B1036, 0xFF0E2A47, 0xFF2B0F2A} : new int[]{0xFFFFE3F0, 0xFFDDF0FF, 0xFFFFF3D6},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, bg);
            float[][] blobs = {{0.18f, 0.22f, 0.34f}, {0.82f, 0.38f, 0.30f}, {0.35f, 0.78f, 0.36f}, {0.86f, 0.86f, 0.22f}};
            int[] colours = {0xFFFF2D87, 0xFF2EC5FF, 0xFFFFC21A, 0xFF7B4DFF};
            Paint blob = new Paint(Paint.ANTI_ALIAS_FLAG);
            for (int i = 0; i < blobs.length; i++) {
                float cx = blobs[i][0] * w, cy = blobs[i][1] * h, rad = blobs[i][2] * Math.max(w, h);
                blob.setShader(new RadialGradient(cx, cy, rad, colours[i], colours[i] & 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, rad, blob);
            }
            Paint stripe = new Paint(Paint.ANTI_ALIAS_FLAG);
            stripe.setColor(p.dark ? 0x33FFFFFF : 0x55FFFFFF);
            stripe.setStrokeWidth(dp(6));
            for (int x = -h; x < w; x += dp(34)) c.drawLine(x, h, x + h, 0, stripe);
        }

        private void build(int w, int h) {
            if (Build.VERSION.SDK_INT < 31) return;
            if (wall == null) {
                wall = new RenderNode("iePreviewWall");
                blurred = new RenderNode("iePreviewBlur");
            }
            if (w != builtW || h != builtH) {
                wall.setPosition(0, 0, w, h);
                RecordingCanvas rc = wall.beginRecording(w, h);
                paintWall(rc, w, h);
                wall.endRecording();
                blurred.setPosition(0, 0, w, h);
                RecordingCanvas bc = blurred.beginRecording(w, h);
                bc.drawRenderNode(wall);
                blurred.endRecording();
                builtW = w;
                builtH = h;
                builtBlur = -1;
            }
            if (builtBlur != s.blur) {
                RenderEffect clamp = RenderEffect.createColorFilterEffect(
                        new ColorMatrixColorFilter(GlassBubbleHook.clampMatrix(p.dark)));
                float rad = s.blur / 100f * 36f * density;
                blurred.setRenderEffect(rad > 0.5f
                        ? RenderEffect.createChainEffect(clamp, RenderEffect.createBlurEffect(rad, rad, Shader.TileMode.CLAMP))
                        : clamp);
                builtBlur = s.blur;
            }
        }

        @Override protected void onDraw(Canvas c) {
            ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine.withBypass(() -> drawPreview(c));
        }

        private void drawPreview(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            boolean hw = c.isHardwareAccelerated() && Build.VERSION.SDK_INT >= 31;
            if (hw) {
                build(w, h);
                c.drawRenderNode(wall);
            } else {
                paintWall(c, w, h);
            }
            float pad = dp(14);
            int received = p.dark ? 0xFF262626 : 0xFFEFEFEF;
            int sent = s.custom ? s.color : 0xFF7B4DFF;
            int header = p.dark ? 0xFF121212 : 0xFFFFFFFF;

            // header
            r.set(0, 0, w, dp(52));
            glass(c, hw, r, 0, header, null);
            text.setColor(GlassBubbleHook.textFor(GlassBubbleHook.readableTint(header, p.dark), p.dark));
            text.setFakeBoldText(true);
            c.drawText(I18n.t(ctx, R.string.ig_glass_chat_preview_title), pad + dp(40), dp(32), text);
            text.setFakeBoldText(false);
            fill.setColor(0xFF8E8E93);
            c.drawCircle(pad + dp(14), dp(26), dp(14), fill);

            // received bubble with a reaction
            String in = I18n.t(ctx, R.string.ig_glass_chat_preview_in);
            float bw = Math.min(w * 0.72f, text.measureText(in) + dp(28));
            r.set(pad, dp(70), pad + bw, dp(70) + dp(40));
            glass(c, hw, r, dp(20), s.custom ? customReceived(received) : received, in);
            r.set(pad + dp(10), dp(104), pad + dp(10) + dp(36), dp(104) + dp(24));
            glass(c, hw, r, dp(12), received, "❤️");

            // quoted reply + sent bubble
            String reply = I18n.t(ctx, R.string.ig_glass_chat_preview_reply);
            text.setTextSize(11.5f * density);
            text.setColor(p.dark ? 0xCCFFFFFF : 0xCC000000);
            float rw = text.measureText(reply);
            c.drawText(reply, w - pad - rw, dp(152), text);
            text.setTextSize(12.5f * density);
            float qw = Math.min(w * 0.6f, text.measureText(in) + dp(24));
            r.set(w - pad - qw, dp(158), w - pad, dp(158) + dp(34));
            glass(c, hw, r, dp(17), received, in);
            text.setTextSize(13.5f * density);
            String out = I18n.t(ctx, R.string.ig_glass_chat_preview_out);
            float ow = text.measureText(out) + dp(28);
            r.set(w - pad - ow, dp(196), w - pad, dp(196) + dp(40));
            glass(c, hw, r, dp(20), sent, out);

            // message bar
            r.set(pad, h - dp(56), w - pad, h - dp(14));
            glass(c, hw, r, dp(21), header, null);
            text.setColor(p.dark ? 0x99FFFFFF : 0x99000000);
        }

        private int customReceived(int received) {
            return GlassBubbleHook.over(s.color, 0.35f, received);
        }

        @android.annotation.SuppressLint("NewApi") // hw is false below Android 12, so drawRenderNode never runs there
        private void glass(Canvas c, boolean hw, RectF box, float radius, int rawTint, String label) {
            int tint = GlassBubbleHook.readableTint(rawTint, p.dark);
            int fg = GlassBubbleHook.textFor(tint, p.dark);
            float a = GlassBubbleHook.alphaFor(tint, fg, p.dark);
            int save = c.save();
            clip.reset();
            clip.addRoundRect(box, radius, radius, Path.Direction.CW);
            c.clipPath(clip);
            if (hw && blurred != null) c.drawRenderNode(blurred);
            fill.setShader(null);
            fill.setColor((Math.round(a * 255) << 24) | (tint & 0xFFFFFF));
            c.drawRect(box, fill);
            c.restoreToCount(save);
            float sw = Math.max(1f, density * 0.75f);
            rim.setStrokeWidth(sw);
            rim.setColor(p.dark ? 0x40FFFFFF : 0x30FFFFFF);
            c.drawRoundRect(box.left + sw / 2, box.top + sw / 2, box.right - sw / 2, box.bottom - sw / 2,
                    Math.max(0, radius - sw / 2), Math.max(0, radius - sw / 2), rim);
            if (label != null) {
                text.setColor(fg);
                float tw = text.measureText(label);
                Paint.FontMetrics fm = text.getFontMetrics();
                float y = box.centerY() - (fm.ascent + fm.descent) / 2f;
                c.drawText(label, box.centerX() - Math.min(tw, box.width() - dp(16)) / 2f, y, text);
            }
        }
    }

    /** A colour swatch drawn by hand under the theme bypass, so a custom theme can't recolour it. */
    private static final class Dot extends View {
        final int color;
        int ring;
        float ringWidth;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Dot(Context c, int color) {
            super(c);
            this.color = color | 0xFF000000;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float r = Math.min(getWidth(), getHeight()) / 2f;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine.withBypass(() -> {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(color);
                canvas.drawCircle(cx, cy, r - ringWidth / 2f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(ringWidth);
                paint.setColor(ring);
                canvas.drawCircle(cx, cy, r - ringWidth / 2f, paint);
            });
        }
    }
}
