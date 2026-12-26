package ps.reso.instaeclipse.library.ui;

import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.library.android.MediaLibraryRuntime;
import ps.reso.instaeclipse.library.core.LibraryItem;
import ps.reso.instaeclipse.library.core.MediaLibrary;


import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;

/**
 * Opens one library item at a time: photos with pinch/double-tap zoom, videos with the platform
 * player (streamed from the module's own provider, so no copy is written anywhere). A horizontal
 * fling moves to the previous/next item of the list that opened the viewer. Not exported.
 */
public final class LibraryViewerActivity extends AppCompatActivity {
    public static final String EXTRA_IDS = "ids";
    public static final String EXTRA_INDEX = "index";

    private MediaLibrary library;
    private ArrayList<String> ids;
    private int index;
    private FrameLayout stage;
    private FrameLayout root;
    private TextView caption;
    private ZoomImageView image;
    private VideoView video;
    private ImageButton download;
    private int generation;
    private boolean foreground;

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private ImageButton action(int icon, int label) {
        ImageButton button = new ImageButton(this);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setImageResource(icon);
        button.setColorFilter(Color.WHITE);
        button.setContentDescription(getString(label));
        return button;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ids = getIntent().getStringArrayListExtra(EXTRA_IDS);
        index = savedInstanceState != null ? savedInstanceState.getInt(EXTRA_INDEX)
                : getIntent().getIntExtra(EXTRA_INDEX, 0);
        if (ids == null || ids.isEmpty()) {
            finish();
            return;
        }
        index = Math.max(0, Math.min(index, ids.size() - 1));
        stage = new FrameLayout(this);
        FrameLayout root = new FrameLayout(this);
        // Instagram's own viewer: dark top fading to graphite, media in a rounded card sized to it.
        root.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff15181d, 0xff1b1e23, 0xff3b3d41}));
        this.root = root;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton close = action(android.R.drawable.ic_menu_close_clear_cancel, android.R.string.cancel);
        close.setOnClickListener(v -> finish());
        bar.addView(close, dp(48), dp(48));
        caption = new TextView(this);
        caption.setTextColor(Color.WHITE);
        caption.setMaxLines(2);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        download = action(android.R.drawable.stat_sys_download, R.string.media_library_export);
        download.setVisibility(View.GONE);
        bar.addView(download, dp(48), dp(48));
        root.addView(bar, new FrameLayout.LayoutParams(-1, dp(60)));
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        surface.setColor(Color.TRANSPARENT);
        surface.setCornerRadius(dp(18));
        stage.setBackground(surface);
        stage.setClipToOutline(true);
        FrameLayout.LayoutParams area = new FrameLayout.LayoutParams(-1, -1);
        area.setMargins(dp(12), dp(72), dp(12), dp(24));
        root.addView(stage, area);
        setContentView(root);
        submit(() -> {
            try {
                MediaLibrary loaded = MediaLibraryRuntime.get(getApplicationContext());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    library = loaded;
                    show();
                });
            } catch (Exception failure) {
                runOnUiThread(this::finish);
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(EXTRA_INDEX, index);
    }

    private void submit(Runnable work) {
        try {
            MediaLibraryActivity.IO.execute(() -> {
                try { work.run(); }
                catch (RuntimeException unavailable) { unavailable(); }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) { unavailable(); }
    }

    private void unavailable() {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed())
                ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, R.string.media_library_item_unavailable, Toast.LENGTH_SHORT).show();
        });
    }

    private void step(int delta) {
        int next = index + delta;
        if (next < 0 || next >= ids.size()) return;
        index = next;
        show();
    }

    private void show() {
        VideoView old = video;
        video = null;
        if (old != null) {
            old.setOnPreparedListener(null);
            old.setOnErrorListener(null);
            old.stopPlayback();
        }
        if (image != null) Glide.with(this).clear(image);
        stage.removeAllViews();
        image = null;
        video = null;
        int request = ++generation;
        String uuid = ids.get(index);
        download.setVisibility(View.GONE);
        caption.setText(null);
        submit(() -> {
            LibraryItem item = library.get(uuid);
            boolean valid = valid(item);
            runOnUiThread(() -> {
                if (request != generation || isFinishing() || isDestroyed()) return;
                if (!valid) { caption.setText(R.string.media_library_item_unavailable); return; }
                render(item);
            });
        });
    }

    private boolean valid(LibraryItem item) {
        try {
            // Received view-once/twice copies are exactly what the library keeps: never refuse them.
            return item != null && !item.isTrashed() && item.isAvailable()
                    && library.blobs().verify(item.sha256, item.sizeBytes);
        } catch (java.io.IOException | RuntimeException failure) { return false; }
    }

    @androidx.annotation.RequiresApi(29)
    private void export(LibraryItem item) {
        new androidx.appcompat.app.AlertDialog.Builder(this).setMessage(R.string.media_library_export_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.media_library_export, (dialog, which) -> submit(() -> {
                    try {
                        if (android.os.Build.VERSION.SDK_INT < 29) return;
                        LibraryItem current = library.get(item.uuid);
                        if (!valid(current) || current.fromMe != item.fromMe || !java.util.Objects.equals(current.messageKey, item.messageKey) || !item.sha256.equals(current.sha256)
                                || !item.accountKey.equals(current.accountKey) || !item.packageName.equals(current.packageName)
                                || !item.threadKey.equals(current.threadKey)) throw new java.io.IOException();
                        String ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(item.mimeType);
                        try (var in = library.blobs().open(item.sha256)) {
                            ps.reso.instaeclipse.library.android.GallerySaver.save(getApplicationContext(), in,
                                    item.mimeType, "InstaEclipse-" + item.uuid + (ext == null ? "" : "." + ext),
                                    "DCIM/Instagram Library/");
                        }
                        runOnUiThread(() -> ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, R.string.media_library_exported, Toast.LENGTH_SHORT).show());
                    } catch (Exception failure) {
                        runOnUiThread(() -> ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, R.string.media_library_item_unavailable, Toast.LENGTH_LONG).show());
                    }
                })).show();
    }

    private void render(LibraryItem item) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            download.setVisibility(View.VISIBLE);
            download.setOnClickListener(v -> export(item));
        }
        StringBuilder text = new StringBuilder();
        if (ids.size() > 1) text.append(index + 1).append('/').append(ids.size());
        if (item.messageTimestamp > 0) {
            if (text.length() > 0) text.append(" · ");
            text.append(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(new Date(item.messageTimestamp)));
        }
        if (item.caption != null) text.append('\n').append(item.caption);
        caption.setText(text);
        if (item.isVideo()) {
            video = new VideoView(this);
            // Exact bounds: VideoView then fits the video's aspect to the screen. Wrap-content kept the
            // file's own pixel size, so a 360x640 Direct video showed as a small box.
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
            stage.addView(video, params);
            VideoView player = video;
            try {
                video.setVideoPath(library.fileOf(item).getAbsolutePath());
            } catch (java.io.IOException invalid) {
                caption.setText(R.string.media_library_item_unavailable);
                return;
            }
            video.setOnErrorListener((mp, what, extra) -> {
                if (video != player || isDestroyed() || isFinishing()) return true;
                ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, R.string.media_library_cannot_play, Toast.LENGTH_LONG).show();
                return true;
            });
            video.setOnPreparedListener(mp -> {
                if (video != player || isDestroyed() || isFinishing()) return;
                fitStage(mp.getVideoWidth(), mp.getVideoHeight());
                if (foreground) player.start();
                controls(player);
            });
            attachSwipe(video);
        } else {
            image = new ZoomImageView(this);
            int request = generation;
            stage.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            try {
                Glide.with(this).load(library.fileOf(item)).diskCacheStrategy(DiskCacheStrategy.NONE)
                        .into(new com.bumptech.glide.request.target.CustomViewTarget<ImageView, Drawable>(image) {
                            @Override
                            public void onResourceReady(Drawable resource,
                                                        @Nullable com.bumptech.glide.request.transition.Transition<? super Drawable> transition) {
                                if (request == generation && !isDestroyed()) {
                                    fitStage(resource.getIntrinsicWidth(), resource.getIntrinsicHeight());
                                    ((ZoomImageView) view).setDrawable(resource);
                                }
                            }

                            @Override
                            protected void onResourceCleared(@Nullable Drawable placeholder) {
                                view.setImageDrawable(null);
                            }

                            @Override
                            public void onLoadFailed(@Nullable Drawable errorDrawable) {
                                if (request == generation && !isDestroyed()) caption.setText(R.string.media_library_item_unavailable);
                            }
                        });
            } catch (java.io.IOException invalid) {
                caption.setText(R.string.media_library_item_unavailable);
            }
        }
    }

    private void controls(VideoView player) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0x66000000);
        ImageButton toggle = action(android.R.drawable.ic_media_play, android.R.string.ok);
        toggle.setOnClickListener(v -> {
            if (player.isPlaying()) player.pause(); else player.start();
        });
        bar.addView(toggle, dp(48), dp(48));
        SeekBar seek = new SeekBar(this);
        seek.setMax(Math.max(1, player.getDuration()));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user) player.seekTo(value);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        bar.addView(seek, new LinearLayout.LayoutParams(0, dp(48), 1));
        TextView time = new TextView(this);
        time.setTextColor(Color.WHITE);
        time.setPadding(0, 0, dp(12), 0);
        bar.addView(time);
        stage.addView(bar, new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM));
        bar.post(new Runnable() {
            @Override public void run() {
                if (player != video || isDestroyed() || !bar.isAttachedToWindow()) return;
                boolean playing = player.isPlaying();
                toggle.setImageResource(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
                toggle.setContentDescription(playing ? "Pause" : "Play");
                if (!seek.isPressed()) seek.setProgress(player.getCurrentPosition());
                int seconds = (seek.getMax() - seek.getProgress() + 999) / 1000;
                time.setText(String.format(java.util.Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60));
                bar.postDelayed(this, playing ? 200 : 400);
            }
        });
    }

    @Override protected void onResume() { super.onResume(); foreground = true; }

    @Override protected void onDestroy() {
        generation++;
        VideoView old = video;
        video = null;
        if (old != null) {
            old.setOnPreparedListener(null);
            old.setOnErrorListener(null);
            old.stopPlayback();
        }
        video = null;
        super.onDestroy();
    }

    private void attachSwipe(View view) {
        GestureDetector detector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(@Nullable MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (Math.abs(vx) > Math.abs(vy) * 1.5f && Math.abs(vx) > 800) {
                    step(vx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        view.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) v.performClick();
            detector.onTouchEvent(event);
            return true;
        });
    }

    @Override
    protected void onPause() {
        foreground = false;
        if (video != null) video.pause();
        super.onPause();
    }

    /**
     * Sizes the rounded card to the media's aspect inside the free area, so the media fills it
     * edge to edge (no letterbox bars), centered like Instagram's viewer.
     */
    private void fitStage(int mediaWidth, int mediaHeight) {
        if (root == null || stage == null) return;
        if (root.getWidth() == 0) { root.post(() -> fitStage(mediaWidth, mediaHeight)); return; }
        int freeW = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight() - dp(24);
        int freeH = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom() - dp(96);
        FrameLayout.LayoutParams area = new FrameLayout.LayoutParams(-1, -1);
        if (mediaWidth > 0 && mediaHeight > 0 && freeW > 0 && freeH > 0) {
            float scale = Math.min(freeW / (float) mediaWidth, freeH / (float) mediaHeight);
            area = new FrameLayout.LayoutParams(Math.round(mediaWidth * scale), Math.round(mediaHeight * scale));
            area.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
            area.topMargin = dp(72) + Math.max(0, (freeH - area.height) / 2);
        } else area.setMargins(dp(12), dp(72), dp(12), dp(24));
        stage.setLayoutParams(area);
    }

    /** Matrix-based zoom: pinch, double tap, pan while zoomed, fling to change item at 1x. */
    private final class ZoomImageView extends androidx.appcompat.widget.AppCompatImageView {
        private final Matrix matrix = new Matrix();
        private float baseScale = 1f;
        private float zoom = 1f;
        private final ScaleGestureDetector scaler;
        private final GestureDetector gestures;

        ZoomImageView(android.content.Context context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            scaler = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector detector) {
                    float factor = detector.getScaleFactor();
                    float next = Math.max(1f, Math.min(6f, zoom * factor));
                    factor = next / zoom;
                    zoom = next;
                    matrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
                    clamp();
                    return true;
                }
            });
            gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    if (zoom > 1.01f) fit();
                    else {
                        zoom = 2.5f;
                        matrix.postScale(2.5f, 2.5f, e.getX(), e.getY());
                        clamp();
                    }
                    return true;
                }

                @Override
                public boolean onScroll(@Nullable MotionEvent e1, MotionEvent e2, float dx, float dy) {
                    if (zoom <= 1.01f) return false;
                    matrix.postTranslate(-dx, -dy);
                    clamp();
                    return true;
                }

                @Override
                public boolean onFling(@Nullable MotionEvent e1, MotionEvent e2, float vx, float vy) {
                    if (zoom <= 1.01f && Math.abs(vx) > Math.abs(vy) * 1.5f && Math.abs(vx) > 800) {
                        step(vx < 0 ? 1 : -1);
                        return true;
                    }
                    return false;
                }
            });
        }

        void setDrawable(Drawable drawable) {
            setImageDrawable(drawable);
            post(this::fit);
        }

        private void fit() {
            Drawable d = getDrawable();
            if (d == null || getWidth() == 0 || d.getIntrinsicWidth() <= 0) return;
            baseScale = Math.min(getWidth() / (float) d.getIntrinsicWidth(), getHeight() / (float) d.getIntrinsicHeight());
            zoom = 1f;
            matrix.reset();
            matrix.postScale(baseScale, baseScale);
            matrix.postTranslate((getWidth() - d.getIntrinsicWidth() * baseScale) / 2f,
                    (getHeight() - d.getIntrinsicHeight() * baseScale) / 2f);
            setImageMatrix(matrix);
        }

        private void clamp() {
            Drawable d = getDrawable();
            if (d == null) return;
            RectF bounds = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
            matrix.mapRect(bounds);
            float dx = 0;
            float dy = 0;
            if (bounds.width() <= getWidth()) dx = (getWidth() - bounds.width()) / 2f - bounds.left;
            else if (bounds.left > 0) dx = -bounds.left;
            else if (bounds.right < getWidth()) dx = getWidth() - bounds.right;
            if (bounds.height() <= getHeight()) dy = (getHeight() - bounds.height()) / 2f - bounds.top;
            else if (bounds.top > 0) dy = -bounds.top;
            else if (bounds.bottom < getHeight()) dy = getHeight() - bounds.bottom;
            matrix.postTranslate(dx, dy);
            setImageMatrix(matrix);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            fit();
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            boolean handled = scaler.onTouchEvent(event);
            handled |= gestures.onTouchEvent(event);
            return handled || super.onTouchEvent(event) || true;
        }
    }
}
