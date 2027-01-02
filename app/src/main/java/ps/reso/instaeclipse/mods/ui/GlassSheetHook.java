package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.MotionEvent;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.JitGuard;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.mods.ui.theme.IgThemeEngine;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass sheets: Instagram's bottom sheets (comments, share, post ... menus and other slide-up
 * sheets) rendered through the shared {@link GlassConfig} / {@link GlassLook} system (global
 * settings with optional per-surface overrides for {@link GlassConfig.Surface#SHEETS}).
 */
public final class GlassSheetHook {
    private static final String TAG = "(InstaEclipse | GlassSheet) ";
    private static final String[] CHAIN = {"layout_container_bottom_sheet", "bottom_sheet_container",
            "bottom_sheet_content_container", "bottom_sheet_container_view"};
    private static final Set<View> watched = Collections.newSetFromMap(new WeakHashMap<>());
    /** Last non-null cover drawable seen for a video box, in case IG drops it while playing. */
    private static final Map<View, WeakReference<Drawable>> coverCache = new WeakHashMap<>();
    private static final Map<View, Drawable> clearedInner = new WeakHashMap<>();
    /** Bubble fills we recoloured, with Instagram's colour to put back when glass is turned off. */
    private static final Map<Drawable, Integer> bubbleOriginal = new WeakHashMap<>();
    private static final Map<View, Drawable> bubbleRims = new WeakHashMap<>();
    private static int storyRootId;
    private static int actionId, optionId, saveId, storyListId, sheetId, outerId, dimmerId, rootClipsId, clipsPagerId, clipsVideoId;
    static int assetPickerId, stickerCategoryTileId, trackContainerId;
    static int searchRowId, rowSearchEditId, searchEditId, searchBoxId, searchBarContainerId, searchBarRowId, assetSearchInputRowId;
    private static final int[] chainIds = new int[CHAIN.length];
    private static boolean bubbleLogged, bubbleFailLogged;
    private static boolean idsResolved, logged, clearedLogged, blurFailLogged, softwareLogged;
    private static int missLogs, treeLogs;
    private static float fallbackRadius;
    private static int dumps;

    private GlassSheetHook() {}

    static boolean on() { return FeatureFlags.glassSheets && Build.VERSION.SDK_INT >= 31; }

    /**
     * Called on every activity resume (UIHookManager.setupHooks for the main and modal activities,
     * UIHookManager.noteResumed for every other Instagram activity) and on live toggle.
     *
     * <p>Instagram's bottom sheet navigator ({@code IgFragmentActivity} + its sheet controller)
     * adds an outer {@code bottom_sheet_container} holding {@code background_dimmer} and the sheet
     * ({@code layout_container_bottom_sheet}). The main activity keeps one under
     * {@code activity_and_camera_shared_views_main_container}, other activities (profiles, posts
     * and stories opened from a DM run in a {@code ModalActivity}) keep it under the decor view,
     * and fragments that stack their own sheets (DM thread, story viewer) inflate another one
     * into their own view and rename the inner sheet to a generated id. So the whole window is
     * watched and every outer container found is styled.
     */
    @SuppressLint("DiscouragedApi")
    public static void watchActivity(Activity a) {
        if (a == null || !on()) return;
        try {
            if (!idsResolved) {
                String pkg = a.getPackageName();
                actionId = a.getResources().getIdentifier("action_sheet_container", "id", pkg);
                optionId = a.getResources().getIdentifier("control_option_text", "id", pkg);
                saveId = a.getResources().getIdentifier("pinned_save_row", "id", pkg);
                storyListId = a.getResources().getIdentifier("mimicry_menu_bottom_sheet_list", "id", pkg);
                storyRootId = a.getResources().getIdentifier("reel_viewer_root", "id", pkg);
                sheetId = a.getResources().getIdentifier("layout_container_bottom_sheet", "id", pkg);
                outerId = a.getResources().getIdentifier("bottom_sheet_container", "id", pkg);
                dimmerId = a.getResources().getIdentifier("background_dimmer", "id", pkg);
                rootClipsId = a.getResources().getIdentifier("root_clips_layout", "id", pkg);
                clipsPagerId = a.getResources().getIdentifier("clips_viewer_view_pager", "id", pkg);
                clipsVideoId = a.getResources().getIdentifier("clips_video_container", "id", pkg);
                assetPickerId = a.getResources().getIdentifier("asset_picker", "id", pkg);
                stickerCategoryTileId = a.getResources().getIdentifier("sticker_category_card_tile", "id", pkg);
                trackContainerId = a.getResources().getIdentifier("track_container", "id", pkg);
                searchRowId = a.getResources().getIdentifier("search_row", "id", pkg);
                rowSearchEditId = a.getResources().getIdentifier("row_search_edit_text", "id", pkg);
                searchEditId = a.getResources().getIdentifier("search_edit_text", "id", pkg);
                searchBoxId = a.getResources().getIdentifier("search_box", "id", pkg);
                searchBarContainerId = a.getResources().getIdentifier("search_bar_container", "id", pkg);
                searchBarRowId = a.getResources().getIdentifier("search_bar_row", "id", pkg);
                assetSearchInputRowId = a.getResources().getIdentifier("asset_search_input_row", "id", pkg);
                for (int i = 0; i < CHAIN.length; i++) chainIds[i] = a.getResources().getIdentifier(CHAIN[i], "id", pkg);
                idsResolved = true;
            }
            if (sheetId == 0 || outerId == 0 || a.getWindow() == null) return;
            View root = a.getWindow().peekDecorView();
            if (!(root instanceof ViewGroup g)) return;
            if (watched.add(root)) {
                root.getViewTreeObserver().addOnGlobalLayoutListener(() -> apply(g, false));
            }
            apply(g, true);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ watch: " + t);
        }
    }

    private static final Set<View> commentRoots = Collections.newSetFromMap(new WeakHashMap<>());
    static volatile String commentStatus = "not opened";

    /** Bound to the comments fragment, never to arbitrary share, profile or story sheets. */
    public static void commentsOpened(View comments) {
        if (!on() || !comments.isAttachedToWindow() || !commentRoots.add(comments)) return;
        try {
            CommentOverlay overlay = new CommentOverlay(comments);
            comments.addOnAttachStateChangeListener(overlay);
            comments.getViewTreeObserver().addOnPreDrawListener(overlay);
            commentStatus = "waiting for Reel";
        } catch (Throwable t) {
            commentRoots.remove(comments);
            commentStatus = "listener unavailable";
        }
    }

    private static final class CommentOverlay implements android.view.ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener {
        final View comments;
        final SheetBackdrop finder = new SheetBackdrop();
        final Rect visible = new Rect();
        View video, clips;
        long nextLookup;
        boolean adjusted;
        View filledVideo;
        float appliedScale;
        final int[] position = new int[2];
        View shifted;
        float originalY, appliedY;

        void restoreShift() {
            if (shifted != null && shifted.getTranslationY() == appliedY) shifted.setTranslationY(originalY);
            shifted = null;
        }

        void alignPreview() {
            if (Build.VERSION.SDK_INT < 29) return;
            if (shifted != null && (shifted != video || video.getTranslationY() != appliedY)) restoreShift();
            if (video instanceof SurfaceView || video.getId() != clipsVideoId
                    || video.getWidth() < .95f * clips.getWidth() || video.getRotation() != 0f
                    || clips.getHeight() <= clips.getWidth() || video.getScaleY() < .99f) {
                restoreShift();
                return;
            }
            clips.getLocationInWindow(position);
            int origin = position[1], originX = position[0];
            video.getLocationInWindow(position);
            int left = position[0], top = position[1] - origin;
            comments.getLocationInWindow(position);
            int exposed = position[1] - origin;
            // A full-height translated sheet or fragment may report its origin at zero.
            // The pager and its player still have a measurable, centered letterbox.
            if (exposed <= 0 && comments.getHeight() >= clips.getHeight() * .85f)
                exposed = Math.min(video.getHeight(), clips.getHeight() - 1);
            if (Math.abs(left - originX) > clips.getWidth() * .2f) { restoreShift(); return; }
            projection.reset();
            video.transformMatrixToGlobal(projection);
            axis[0] = axis[1] = axis[2] = 0f;
            axis[3] = video.getHeight();
            projection.mapPoints(axis);
            float projectedHeight = axis[3] - axis[1];
            float parentScale = projectedHeight / (video.getHeight() * video.getScaleY());
            if (!(parentScale >= .5f && parentScale <= 2f)) { restoreShift(); return; }
            if (shifted != null) top -= Math.round((appliedY - originalY) * parentScale);
            int delta = previewShift(top, Math.round(projectedHeight),
                    clips.getHeight(), exposed);
            if (delta == 0) { restoreShift(); return; }
            if (shifted == null) originalY = video.getTranslationY();
            shifted = video;
            appliedY = originalY + delta / parentScale;
            if (video.getTranslationY() != appliedY) video.setTranslationY(appliedY);
            adjusted = true;
            commentStatus = "preview aligned";
        }

        final Map<View,Float> displaced = new WeakHashMap<>();
        final Map<View,Rect> originalClips = new WeakHashMap<>();
        final Rect bounds = new Rect();
        final android.graphics.Matrix projection = new android.graphics.Matrix();
        final float[] axis = new float[4];

        // A clip on the rounded page or Litho host can move independently of
        // clips_video_container. Keep the horizontal and lower crop unchanged.
        final android.graphics.Matrix textureMatrix = new android.graphics.Matrix();
        final android.graphics.Matrix savedMatrix = new android.graphics.Matrix();
        final android.graphics.Matrix appliedMatrix = new android.graphics.Matrix();
        final float[] matrixValues = new float[9];
        android.view.TextureView shiftedTexture;
        View dimmer;
        Drawable previousDim, appliedDim;

        void releaseTexture() {
            if (shiftedTexture != null && shiftedTexture.getTransform(textureMatrix).equals(appliedMatrix))
                shiftedTexture.setTransform(savedMatrix);
            shiftedTexture = null;
        }

        void releaseDimmer() {
            if (dimmer != null && dimmer.getBackground() == appliedDim) dimmer.setBackground(previousDim);
            dimmer = null;
            previousDim = appliedDim = null;
        }

        // Keep the upper part of the live player outside the rounded page's
        // child clip. The pager still sits below the controls, dimmer and sheet.
        View overlayPager;
        android.view.TextureView livePlayer;
        final android.graphics.Matrix playerToPager = new android.graphics.Matrix();
        final RectF coverage = new RectF();
        final android.graphics.Matrix lastProjection = new android.graphics.Matrix();
        final Drawable playerEdge = new Drawable() {
            @Override public void draw(Canvas canvas) {
                android.view.TextureView player = livePlayer;
                if (player == null || !canvas.isHardwareAccelerated() || !player.isAvailable()
                        || !player.isShown() || !comments.isShown() || !on()) return;
                int save = canvas.save();
                try {
                    canvas.clipRect(getBounds());
                    canvas.concat(playerToPager);
                    player.draw(canvas);
                } finally { canvas.restoreToCount(save); }
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };

        void releaseEdge() {
            if (overlayPager != null) overlayPager.getOverlay().remove(playerEdge);
            overlayPager = null;
            livePlayer = null;
        }

        void followPlayer(android.view.TextureView player) {
            if (Build.VERSION.SDK_INT < 31 || clips.getId() != clipsPagerId || !player.isAvailable()
                    || video.getTop() <= 0 || (comments.getHeight() < clips.getHeight() * .85f
                    && (saveId == 0 || comments.findViewById(saveId) == null))) {
                releaseEdge();
                return;
            }
            playerToPager.reset();
            player.transformMatrixToGlobal(playerToPager);
            clips.transformMatrixToLocal(playerToPager);
            coverage.set(0, 0, player.getWidth(), player.getHeight());
            playerToPager.mapRect(coverage);
            int end = previewEdge(video.getTop(), clips.getHeight());
            if (end == 0 || coverage.left > 1 || coverage.top > 1
                    || coverage.right < clips.getWidth() - 1 || coverage.bottom < end) {
                releaseEdge();
                return;
            }
            if (overlayPager != clips) {
                releaseEdge();
                overlayPager = clips;
                playerEdge.setBounds(0, 0, clips.getWidth(), end);
                clips.getOverlay().add(playerEdge);
            }
            if (livePlayer != player || !lastProjection.equals(playerToPager)) {
                livePlayer = player;
                lastProjection.set(playerToPager);
                playerEdge.invalidateSelf();
            }
            playerEdge.setBounds(0, 0, clips.getWidth(), end);
        }

        void checkLayers(android.view.TextureView texture) {
            if (comments.getId() != sheetId || !(comments.getParent() instanceof ViewGroup parent)) return;
            followPlayer(texture);
            if (shiftedTexture != texture) releaseTexture();
            texture.getTransform(textureMatrix);
            textureMatrix.getValues(matrixValues);
            if (android.util.Log.isLoggable("IEDirectTrace", android.util.Log.DEBUG)) {
                GlassProbe.record("reel", comments, clips);
            }
            if (shiftedTexture == null || !textureMatrix.equals(appliedMatrix)) {
                shiftedTexture = null;
                float top = matrixValues[5];
                if (textureMatrix.isAffine() && matrixValues[1] == 0f && matrixValues[3] == 0f
                        && matrixValues[0] >= .99f && textureGap(top, matrixValues[4], texture.getHeight())) {
                    savedMatrix.set(textureMatrix);
                    appliedMatrix.set(textureMatrix);
                    appliedMatrix.postTranslate(0f, -top);
                    texture.setTransform(appliedMatrix);
                    shiftedTexture = texture;
                }
            }
            if (dimmerId == 0) return;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View layer = parent.getChildAt(i);
                if (layer.getId() != dimmerId || !layer.isShown()) continue;
                if (dimmer != layer) releaseDimmer();
                GlassProbe.record("reel", layer, clips);
                Drawable bg = layer.getBackground();
                if (bg == null || bg == appliedDim || layer.getHeight() < clips.getHeight() * .95f) return;
                // Replace only the sheet's own nonuniform shade. Preserve its
                // click handling, animated view alpha and original on dismissal.
                if (bg instanceof GradientDrawable || bg instanceof android.graphics.drawable.LayerDrawable) {
                    dimmer = layer;
                    previousDim = bg;
                    appliedDim = new ColorDrawable(0x52000000);
                    layer.setBackground(appliedDim);
                }
                return;
            }
        }

        void checkPlayerCrop() {
            if (video.getId() != clipsVideoId || !(video instanceof ViewGroup box)) return;
            View player = null;
            for (int i = 0; i < box.getChildCount(); i++) {
                View child = box.getChildAt(i);
                if (child instanceof android.view.TextureView && child.isShown()) {
                    player = child;
                    break;
                }
            }
            if (player == null || player.getWidth() < clips.getWidth() * .95f) {
                releaseEdge();
                player = video;   // a SurfaceView player: its container can still be cropped
            } else {
                GlassProbe.record("reel", player, video);
                checkLayers((android.view.TextureView) player);
            }
            for (View layer = player; layer != null && layer != clips;
                    layer = layer.getParent() instanceof View q ? q : null) {
                if (!layer.getClipBounds(bounds) || layer.getWidth() < clips.getWidth() * .95f) continue;
                Rect old = originalClips.get(layer);
                if (old != null && !ownsCrop(old, bounds)) originalClips.remove(layer);
                if (!previewCrop(bounds.top, bounds.height(), layer.getHeight())) continue;
                originalClips.put(layer, new Rect(bounds));
                bounds.top = 0;
                layer.setClipBounds(bounds);
            }
        }

        boolean ownsCrop(Rect old, Rect now) {
            return now.top == 0 && now.left == old.left && now.right == old.right && now.bottom == old.bottom;
        }

        final Map<View, android.view.ViewOutlineProvider> openedOutlines = new WeakHashMap<>();

        /**
         * Instagram rounds the reduced Reel with an outline sized for that reduction (radius and inset
         * divided by the scale). At full size the same outline cuts a band off the top that grows with
         * the sheet, so it must not clip while the reduction is undone.
         */
        void openOutlines(View decor) {
            if (video instanceof ViewGroup box) {
                for (int i = 0; i < box.getChildCount(); i++) openOutline(box.getChildAt(i));
            }
            for (View v = video; v != null && v != decor; v = v.getParent() instanceof View q ? q : null) {
                openOutline(v);
                if (v.getId() == rootClipsId || (v == clips && rootClipsId == 0)) break;
            }
        }

        private void openOutline(View v) {
            if (!clipsPreview(v, clips.getWidth(), clips.getHeight())) return;
            GlassProbe.record("reelOutline", v, clips);
            openedOutlines.put(v, v.getOutlineProvider());
            v.setClipToOutline(false);
        }

        void restoreOutlines() {
            for (Map.Entry<View, android.view.ViewOutlineProvider> e : openedOutlines.entrySet()) {
                View v = e.getKey();
                // Another provider means Instagram has already finished with this one.
                if (v != null && v.getOutlineProvider() == e.getValue()) v.setClipToOutline(true);
            }
            openedOutlines.clear();
        }

        void resetFill() {
            restoreOutlines();
            releaseEdge();
            releaseTexture();
            releaseDimmer();
            for (Map.Entry<View,Rect> entry : originalClips.entrySet()) {
                View layer = entry.getKey();
                if (layer != null && layer.getClipBounds(bounds) && ownsCrop(entry.getValue(), bounds))
                    layer.setClipBounds(entry.getValue());
            }
            originalClips.clear();
            for (Map.Entry<View,Float> e : displaced.entrySet()) {
                View v = e.getKey();
                if (v != null && v.getTranslationY() == 0f && v.isAttachedToWindow()
                        && comments.isShown()) v.setTranslationY(e.getValue());
            }
            displaced.clear();
            restoreShift();
            if (filledVideo != null && filledVideo.getScaleX() == appliedScale && filledVideo.getScaleY() == appliedScale) {
                filledVideo.setScaleX(1f);
                filledVideo.setScaleY(1f);
            }
            filledVideo = null;
        }

        CommentOverlay(View comments) { this.comments = comments; }

        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) {
            v.removeOnAttachStateChangeListener(this);
            if (v.getViewTreeObserver().isAlive()) v.getViewTreeObserver().removeOnPreDrawListener(this);
            commentRoots.remove(v);
            resetFill();
            video = clips = null;
        }

        @Override public boolean onPreDraw() {
            try {
                if (!on() || !comments.isShown() || clipsVideoId == 0 || comments.getAlpha() <= .01f
                        || !comments.getGlobalVisibleRect(visible)) {
                    resetFill();
                    adjusted = false;
                    return true;
                }
                View decor = comments.getRootView();
                if (actionId != 0 && optionId != 0 && comments.findViewById(actionId) != null
                        && comments.findViewById(optionId) != null) {
                    resetFill();
                    return true;
                }
                if (video == null || !video.isShown() || !video.getGlobalVisibleRect(visible)) {
                    long now = SystemClock.uptimeMillis();
                    if (now < nextLookup) return true;
                    nextLookup = now + 240;
                    clips = clipsPagerId == 0 ? null : decor.findViewById(clipsPagerId);
                    if (clips == null || !clips.isShown())
                        clips = rootClipsId == 0 ? null : decor.findViewById(rootClipsId);
                    resetFill();
                    video = clips == null ? null : finder.findActiveVideoBox(clips, 0);
                    if (video == null && clips != null) video = finder.findActiveReelMedia(clips);
                    if (video == null) { commentStatus = "no visible Reel"; return true; }
                    adjusted = false;
                }
                for (View v = video; v != null; v = v.getParent() instanceof View parent ? parent : null) {
                    if (expandPreview(v, decor.getWidth(), decor.getHeight())) {
                        commentStatus = "preview transform removed";
                        adjusted = true;
                    }
                    if (v == clips) {
                        // Some builds transform the entire root above the pager.
                        if (rootClipsId != 0 && clips.getId() != rootClipsId) {
                            for (View q = clips.getParent() instanceof View p ? p : null;
                                 q != null && q != decor; q = q.getParent() instanceof View p ? p : null) {
                                if (q.getId() != rootClipsId) continue;
                                if (expandPreview(q, decor.getWidth(), decor.getHeight())) {
                                    commentStatus = "preview root transform removed";
                                    adjusted = true;
                                }
                                break;
                            }
                        }
                        break;
                    }
                }
                // Centering can occur inside a translated Litho host. Compensate pure
                // preview offsets separately from simultaneous scale/translation.
                if (video.getId() == clipsVideoId) {
                    for (View v = video.getParent() instanceof View q ? q : null;
                         v != null && v != decor; v = v.getParent() instanceof View q ? q : null) {
                        // A 9:16 page is about 86% of a tall pager.
                        if (v.getWidth() >= clips.getWidth() * .95f && v.getHeight() >= clips.getHeight() * .65f
                                && v.getTranslationY() > 0 && v.getTranslationY() < clips.getHeight() * .4f
                                && Math.abs(v.getTranslationX()) < 1 && v.getScaleY() == 1f) {
                            displaced.put(v, v.getTranslationY());
                            v.setTranslationY(0f);
                        }
                        if (v == clips) break;
                    }
                }
                openOutlines(decor);
                alignPreview();
                checkPlayerCrop();
                GlassProbe.record("reel", video, clips);
                if (video.getId() != clipsVideoId && shifted == null && video.getScaleX() == 1f && video.getScaleY() == 1f
                        && !(video instanceof SurfaceView) && clips.getHeight() > 0 && video.getWidth() >= .95f * clips.getWidth()) {
                    int[] pos = position;
                    video.getLocationInWindow(pos);
                    int videoY = pos[1];
                    clips.getLocationInWindow(pos);
                    float scale = previewFill(videoY - pos[1], video.getHeight(), clips.getHeight());
                    if (scale > 1f) {
                        adjusted = true;
                        commentStatus = "centered preview filled";
                        filledVideo = video;
                        appliedScale = scale;
                        video.setScaleX(scale);
                        video.setScaleY(scale);
                    }
                }
                if (!adjusted) commentStatus = "no full-size scaled layer";
            } catch (Throwable t) {
                commentStatus = "preview inspection failed";
                onViewDetachedFromWindow(comments);
            }
            return true;
        }
    }

    // The sheet covers the bottom of the image. Align its top without zooming if the
    // player is tall enough to cover the entire exposed area, including asymmetric insets.
    static int previewEdge(int inset, int height) {
        if (inset <= 0 || height <= 0 || inset > height / 4) return 0;
        return Math.min(height / 4, 3 * inset);
    }

    static boolean textureGap(float top, float scale, int height) {
        return height > 0 && top > 1f && top <= .32f * height && scale >= .99f && scale <= 1.5f;
    }

    static boolean previewCrop(int top, int visibleHeight, int height) {
        return height > 0 && top > 0 && top <= height * .32f && visibleHeight >= height * .65f;
    }

    /** Whether {@code v} is a page-sized layer that cuts the Reel to its outline. */
    static boolean clipsPreview(View v, int width, int height) {
        return v.getClipToOutline() && width > 0 && v.getWidth() >= width * .95f && v.getHeight() >= height * .65f;
    }

    static int previewShift(int top, int height, int pager, int exposed) {
        if (pager <= 0 || height < pager * .65f || top <= 0 || top > pager * .32f
                || exposed <= 0 || exposed >= pager || exposed > height) return 0;
        return -top;
    }

    /** Undo only a portrait, uniformly reduced preview. Never resize a surface or a feed row. */
    static float previewFill(int top, int videoHeight, int pagerHeight) {
        if (top <= 0 || videoHeight <= 0 || pagerHeight <= videoHeight
                || Math.abs(pagerHeight - videoHeight - 2*top) > 4) return 1f;
        float scale = pagerHeight / (float) videoHeight;
        return scale <= 1.22f ? scale : 1f;
    }

    static boolean expandPreview(View v, int width, int height) {
        if (v instanceof SurfaceView || width <= 0 || height <= width
                || v.getWidth() < width * .88f || v.getHeight() < height * .65f
                || v.getRotation() != 0f || Math.abs(v.getTranslationX()) > width * .20f) return false;
        float sx = v.getScaleX(), sy = v.getScaleY();
        if (sx < .25f || sx >= .9999f || Math.abs(sx - sy) > .025f) return false;
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        return true;
    }

    /** Outer sheet containers found per window, kept: apply() runs on every layout. */
    private static final Map<View, List<WeakReference<View>>> outers = new WeakHashMap<>();
    private static final Map<View, Long> lastScan = new WeakHashMap<>();
    private static final Set<View> rescanPosted = Collections.newSetFromMap(new WeakHashMap<>());
    private static final long SCAN_GAP_MS = 120;

    /** Known outer containers of {@code root}, rescanning the window at most every {@link #SCAN_GAP_MS}. */
    private static List<View> outersOf(ViewGroup root, boolean force) {
        List<WeakReference<View>> known = outers.get(root);
        long now = SystemClock.uptimeMillis();
        Long last = lastScan.get(root);
        if (known == null || force || last == null || now - last >= SCAN_GAP_MS) {
            List<View> found = new ArrayList<>();
            scan(root, found, 0);
            known = new ArrayList<>();
            for (View v : found) known.add(new WeakReference<>(v));
            outers.put(root, known);
            lastScan.put(root, now);
        } else if (rescanPosted.add(root)) {
            // A sheet can appear inside the gap: look again once it has passed.
            root.postDelayed(() -> {
                rescanPosted.remove(root);
                if (on() && root.isAttachedToWindow()) apply(root, false);
            }, SCAN_GAP_MS);
        }
        List<View> out = new ArrayList<>(known.size());
        for (WeakReference<View> r : known) {
            View v = r.get();
            if (v != null && v.isAttachedToWindow()) out.add(v);
        }
        return out;
    }

    /** Visible-tree walk for outer sheet containers; never walks into one (sheets hold long lists). */
    private static void scan(View v, List<View> out, int depth) {
        if (depth > 40) return;
        // Kept while hidden too: the main activity's container and Story Creator asset_picker sit GONE until opened.
        if (v.getId() == outerId && isOuter(v)) { out.add(v); return; }
        if (assetPickerId != 0 && v.getId() == assetPickerId) { out.add(v); return; }
        if (v.getVisibility() == View.GONE) return;
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i), out, depth + 1);
    }

    /** The outer container holds the dimmer and the sheet; the sheet's inner frame reuses the id. */
    private static boolean isOuter(View v) {
        if (!(v instanceof ViewGroup g)) return false;
        for (int i = 0; i < g.getChildCount(); i++) {
            int id = g.getChildAt(i).getId();
            if ((dimmerId != 0 && id == dimmerId) || id == sheetId) return true;
        }
        return false;
    }

    /** The sheet inside an outer container: the {@code layout_container_bottom_sheet} child, or the
     *  child holding the inner {@code bottom_sheet_container} when the id was renamed. */
    private static View sheetIn(View outer) {
        if (assetPickerId != 0 && outer.getId() == assetPickerId) return outer;
        if (!(outer instanceof ViewGroup g)) return null;
        View renamed = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getId() == sheetId) return ch;
            if (renamed == null && ch instanceof ViewGroup cg && ch.getId() != dimmerId) {
                for (int j = 0; j < cg.getChildCount(); j++) {
                    if (cg.getChildAt(j).getId() == outerId) { renamed = ch; break; }
                }
            }
        }
        return renamed;
    }

    private static void apply(ViewGroup root, boolean fromResume) {
        if (!on() || root.getChildCount() == 0) return;
        try {
            for (View outer : outersOf(root, fromResume)) {
                if (!outer.isShown()) continue;
                View sheet = sheetIn(outer);
                if (sheet != null && sheet.isShown()) {
                    applySheet(sheet, fromResume);
                    // Collections and comments both reduce the live Reel behind a bottom sheet.
                    View pager = clipsPagerId == 0 ? null : root.findViewById(clipsPagerId);
                    if (pager != null && pager.isShown() && pager.getHeight() >= root.getHeight() * .8f
                            && pager.getWidth() >= root.getWidth() * .9f
                            && pager.getGlobalVisibleRect(new Rect())) {
                        View action = actionId == 0 ? null : sheet.findViewById(actionId);
                        if (action != null && action.isShown() && optionId != 0
                                && action.findViewById(optionId) != null) {
                            ReelMenu.attach(sheet, action);
                        } else {
                            commentsOpened(sheet);
                            if (saveId != 0 && sheet.findViewById(saveId) != null)
                                GlassProbe.record("reelSave", sheet, pager);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ " + t);
        }
    }

    static int menuRest(int viewport, int height, int contentHeight, int contentTop) {
        // A MATCH_PARENT shell often holds an already bottom-aligned native panel.
        // Only constrain genuinely full-height content, and count its own inset once.
        if (viewport <= 0 || height < viewport * .90f || contentHeight < viewport * .90f
                || contentTop < 0 || contentTop > viewport * .10f) return 0;
        return Math.max(0, Math.round(viewport * .40f) - contentTop);
    }

    /** A temporary lower bound on the top of a full-height Reel options sheet.
     * Observe the swipe without consuming it or replacing Instagram's touch listeners. */
    private static final class ReelMenu implements android.view.ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener {
        private static final Map<View, WeakReference<ReelMenu>> menus = new WeakHashMap<>();
        private static final Set<java.lang.reflect.Method> installed = new java.util.HashSet<>();
        final View sheet, action, decor;
        final int[] pos = new int[2];
        float down, distance, original, applied = Float.NaN;
        boolean tracking, expanded;
        long release;

        ReelMenu(View sheet, View action) {
            this.sheet = sheet;
            this.action = action;
            decor = sheet.getRootView();
        }

        static void attach(View sheet, View action) {
            View root = sheet.getRootView();
            WeakReference<ReelMenu> ref = menus.get(root);
            ReelMenu old = ref == null ? null : ref.get();
            if (old != null && old.action == action && old.sheet == sheet) return;
            if (old != null) old.remove();
            android.content.Context ctx = sheet.getContext();
            for (int i = 0; i < 12 && !(ctx instanceof Activity)
                    && ctx instanceof android.content.ContextWrapper w; i++) ctx = w.getBaseContext();
            if (!(ctx instanceof Activity a)) return;
            try {
                java.lang.reflect.Method method = a.getClass().getMethod("dispatchTouchEvent", MotionEvent.class);
                if (!installed.contains(method)) {
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            JitGuard.tick(param.method);
                            if (menus.isEmpty() || !(param.thisObject instanceof Activity owner)
                                    || owner.getWindow() == null) return;
                            WeakReference<ReelMenu> r = menus.get(owner.getWindow().peekDecorView());
                            ReelMenu menu = r == null ? null : r.get();
                            if (menu != null && param.args[0] instanceof MotionEvent event) menu.observe(event);
                        }
                    });
                    installed.add(method);
                }
                ReelMenu m = new ReelMenu(sheet, action);
                menus.put(root, new WeakReference<>(m));
                action.addOnAttachStateChangeListener(m);
                sheet.getViewTreeObserver().addOnPreDrawListener(m);
            } catch (Throwable t) { ModuleLog.errorOnce(TAG + "Reel menu " + t.getClass().getSimpleName()); }
        }

        void observe(MotionEvent e) {
            if (expanded || !on() || !sheet.isShown()) return;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                sheet.getLocationOnScreen(pos);
                down = e.getRawY();
                tracking = down >= pos[1];
            } else if (tracking && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                distance = Math.max(0, down - e.getRawY());
                if (distance > 18 * sheet.getResources().getDisplayMetrics().density) {
                    expanded = true;
                    release = SystemClock.uptimeMillis();
                }
                sheet.invalidate();
            } else if (e.getActionMasked() != MotionEvent.ACTION_MOVE) {
                tracking = false;
                distance = 0;
                sheet.invalidate();
            }
        }

        @Override public boolean onPreDraw() {
            if (!on() || !action.isShown() || !sheet.isShown() || !(sheet.getParent() instanceof View parent)
                    || parent.getWidth() >= parent.getHeight()) { remove(); return true; }
            sheet.getLocationInWindow(pos);
            int shellTop = pos[1];
            action.getLocationInWindow(pos);
            int rest = menuRest(parent.getHeight(), sheet.getHeight(), action.getHeight(), pos[1] - shellTop);
            float minimum = Math.max(0f, rest - distance - sheet.getTop());
            if (expanded) {
                float remaining = Math.max(0f, 1f - (SystemClock.uptimeMillis() - release) / 210f);
                minimum *= remaining * remaining;
                if (remaining > 0f) sheet.postInvalidateOnAnimation();
            }
            float nativeY = sheet.getTranslationY();
            if (nativeY == applied) nativeY = original;
            else original = nativeY;
            float next = minimum > 0f ? Math.max(nativeY, minimum) : nativeY;
            applied = next > nativeY ? next : Float.NaN;
            if (sheet.getTranslationY() != next) sheet.setTranslationY(next);
            GlassProbe.record("reelMenu", sheet, action);
            return true;
        }

        private void remove() {
            action.removeOnAttachStateChangeListener(this);
            if (sheet.getViewTreeObserver().isAlive()) sheet.getViewTreeObserver().removeOnPreDrawListener(this);
            if (sheet.getTranslationY() == applied) sheet.setTranslationY(original);
            menus.remove(decor);
        }
        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { remove(); }
    }

    private static void applySheet(View sheet, boolean fromResume) {
        try {
            List<View> chain = new ArrayList<>();
            chain.add(sheet);
            collectChain(sheet, chain, 0);
            View carrier = null;
            int color = 0;
            for (View v : chain) {
                Drawable bg = v.getBackground();
                if (bg instanceof SheetGlass sg) { carrier = v; color = sg.color; break; }
                int c = fillColor(bg);
                if (c != 0 && Color.alpha(c) > 0) { carrier = v; color = c; break; }
            }
            boolean assetPicker = assetPickerId != 0 && sheet.getId() == assetPickerId;
            if (carrier == null && !assetPicker) {
                // Newer sheets (the share sheet on IG 460) paint the fill on an unnamed child
                // further down: take the first full-width plain fill near the sheet's top.
                View found = findFill(sheet, sheet.getWidth(), 0);
                if (found != null) {
                    // The fill can sit on a header strip only, with the body painting the same
                    // colour on its own: glass the whole sheet and clear the inner fills below.
                    // The parent holding the strip is what Instagram slides (translationY), while the
                    // sheet container itself spans the whole screen above it.
                    boolean done = found.getBackground() instanceof SheetGlass;
                    color = done ? ((SheetGlass) found.getBackground()).color : fillColor(found.getBackground());
                    carrier = done || !(found.getParent() instanceof ViewGroup pg) || pg == sheet ? found : pg;
                    if (!done && treeLogs < 2) {
                        treeLogs++;
                        StringBuilder sb = new StringBuilder();
                        tree(sheet, 0, sb);
                        ModuleLog.line(TAG + "fill below the sheet on " + name(found) + ":" + sb);
                    }
                    if (!done) {
                        float density = sheet.getResources().getDisplayMetrics().density;
                        fallbackRadius = topRadius(found.getBackground(), density);
                    }
                }
            }
            View story = storyRootId == 0 ? null : sheet.getRootView().findViewById(storyRootId);
            View storyList = storyListId == 0 ? null : sheet.findViewById(storyListId);
            boolean storyMenu = !assetPicker && story != null && story.isShown() && sheet.getHeight() > 0
                    && sheet.getHeight() < sheet.getRootView().getHeight() * .8f;
            if (assetPicker && carrier == null && sheet.getWidth() > 0) {
                float density = sheet.getResources().getDisplayMetrics().density;
                Drawable bg = sheet.getBackground();
                int sampled = bg == null ? 0 : GlassMenuHook.sampleColor(bg, Math.max(64, sheet.getWidth()), Math.max(64, sheet.getHeight()));
                carrier = sheet;
                color = Color.alpha(sampled) >= 160 ? (sampled | 0xFF000000) : 0xFF1C1F24;
                fallbackRadius = bg != null && topRadius(bg, density) > 0 ? topRadius(bg, density) : 24f * density;
            } else if (storyMenu && carrier == null && sheet.getWidth() > 0) {
                carrier = sheet;
                color = 0xff20252b;
                fallbackRadius = 24 * sheet.getResources().getDisplayMetrics().density;
            }
            if (carrier == null) {
                if (missLogs < 3) {
                    missLogs++;
                    StringBuilder sb = new StringBuilder();
                    for (View v : chain) sb.append(' ').append(name(v)).append('=')
                            .append(v.getBackground() == null ? "-" : v.getBackground().getClass().getName());
                    sb.append(" | tree:");
                    tree(sheet, 0, sb);
                    ModuleLog.line(TAG + "no plain sheet background:" + sb);
                }
                return;
            }
            SheetGlass glass;
            if (carrier.getBackground() instanceof SheetGlass existing) {
                glass = existing;
                if (fromResume) glass.refresh(carrier);
                else if (carrier.isShown()) glass.onLayoutChanged(carrier);
            } else {
                float density = carrier.getResources().getDisplayMetrics().density;
                float r = topRadius(carrier.getBackground(), density);
                if (r <= 0f && fallbackRadius > 0f) r = fallbackRadius;
                if (r <= 0f && assetPicker) r = 24f * density;
                glass = new SheetGlass(carrier, color, r,
                        carrier.getBackground(), density);
                carrier.setBackground(glass);
                glass.follow(carrier);
                if (!logged) {
                    logged = true;
                    ModuleLog.line(TAG + "✅ sheet glass on " + name(carrier));
                }
            }
            int remapped = color;
            if (IgThemeEngine.isActive()) {
                try { remapped = IgColorRemapEngine.remap(color); } catch (Throwable ignored) {}
            }
            clearInner(carrier, color, remapped, carrier.getWidth(), 0);
            if (storyMenu) {
                GlassProbe.record("storySheet", sheet, carrier);
                if (storyList instanceof ViewGroup list && list.isShown()) {
                    clearStoryCards(list, list.getWidth(), 0);
                    if (Build.VERSION.SDK_INT >= 33) StoryListGlass.install(list);
                } else {
                    clearStoryCards(sheet, sheet.getWidth(), 0);
                }
            }
            styleSearchBars(carrier, remapped, carrier.getWidth(), 0, false);
            if (assetPicker) styleAssetPickerRows(carrier, remapped, carrier.getWidth(), 0);
            bubbles(carrier, remapped, carrier.getWidth(), 0);
            clipListsAboveFooters(carrier, carrier.getWidth(), 0);
            if (dumps < 3 && carrier.getHeight() > 0) {
                dumps++;
                StringBuilder sb = new StringBuilder();
                dump(carrier, carrier.getWidth(), 0, sb);
                ModuleLog.line(TAG + "inside the sheet (#" + Integer.toHexString(color) + "):" + sb);
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ " + t);
        }
    }

    // RecyclerView decorations draw outside the row background. Filter only flat, opaque
    // dark-grey patches on the Story options list. Preserve text, icons and image detail.
    @android.annotation.TargetApi(33)
    private static final class StoryListGlass implements View.OnAttachStateChangeListener,
            android.view.ViewTreeObserver.OnPreDrawListener {
        private static final Set<View> active = Collections.newSetFromMap(new WeakHashMap<>());
        private final ViewGroup list;
        private static final String SOURCE =
                "uniform shader content;" +
                "half4 main(float2 p) {" +
                "  half4 c = content.eval(p);" +
                "  if (c.a < 0.99 || c.r < 0.10 || c.r > 0.205 ||" +
                "      abs(c.g-c.r-0.020) > 0.026 || abs(c.b-c.g-0.021) > 0.026) return c;" +
                "  half4 diff = abs(c-content.eval(p+float2(2.0,0.0))) +" +
                "               abs(c-content.eval(p-float2(2.0,0.0)));" +
                "  if (max(max(diff.r,diff.g),diff.b) > 0.025) return c;" +
                "  return half4(0.085,0.085,0.085,0.12);" +
                "}";

        StoryListGlass(ViewGroup list) { this.list = list; }

        static void install(ViewGroup list) {
            if (active.contains(list) || !list.isAttachedToWindow() || !list.isHardwareAccelerated()
                    || GlassConfig.resolve(GlassConfig.Surface.SHEETS).style == GlassConfig.Style.SOLID
                    || hasVideo(list)) return;
            try {
                android.graphics.RuntimeShader shader = new android.graphics.RuntimeShader(SOURCE);
                StoryListGlass guard = new StoryListGlass(list);
                list.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"));
                active.add(list);
                list.addOnAttachStateChangeListener(guard);
                list.getViewTreeObserver().addOnPreDrawListener(guard);
                GlassProbe.record("storyCard", list, null);
            } catch (RuntimeException e) {
                ModuleLog.errorOnce(TAG + "Story menu shader: " + e.getClass().getSimpleName());
            }
        }

        private static boolean hasVideo(View v) {
            if (v instanceof SurfaceView || v instanceof android.view.TextureView) return true;
            if (v instanceof ViewGroup g) {
                for (int i = 0; i < g.getChildCount(); i++) if (hasVideo(g.getChildAt(i))) return true;
            }
            return false;
        }

        @Override public boolean onPreDraw() {
            if (!on() || !list.isShown() || hasVideo(list)
                    || GlassConfig.resolve(GlassConfig.Surface.SHEETS).style == GlassConfig.Style.SOLID) remove();
            return true;
        }

        private void remove() {
            list.removeOnAttachStateChangeListener(this);
            if (list.getViewTreeObserver().isAlive()) list.getViewTreeObserver().removeOnPreDrawListener(this);
            if (active.remove(list)) list.setRenderEffect(null);
        }

        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { remove(); }
    }

    private static void clearStoryCards(View parent, int width, int depth) {
        if (!(parent instanceof ViewGroup group) || width <= 0 || depth > 12) return;
        float density = parent.getResources().getDisplayMetrics().density;
        for (int i = 0; i < group.getChildCount(); i++) {
            View item = group.getChildAt(i);
            if (item.getVisibility() != View.VISIBLE) continue;
            if (item.getWidth() >= .72f * width && item.getHeight() >= 40 * density) {
                Drawable bg = item.getBackground();
                if (bg != null && !(bg instanceof SheetGlass) && !clearedInner.containsKey(item)) {
                    if (!bubbleAlpha.containsKey(bg) && !(bg instanceof android.graphics.drawable.BitmapDrawable)
                            && !(item instanceof android.widget.ImageView)) {
                        int fill = item.getBackgroundTintList() == null ? fillColor(shapeOf(bg))
                                : item.getBackgroundTintList().getDefaultColor();
                        if (fill == 0) fill = GlassMenuHook.sampleColor(bg, item.getWidth(), item.getHeight());
                        if (Color.alpha(fill) >= 200 && neutralNear(fill, ANY_NEUTRAL)) {
                            GlassProbe.record("storyCard", item, parent);
                            // Preserve tint, corners, state lists and ripples. restoreBubbles restores alpha.
                            Drawable card = bg.mutate();
                            bubbleAlpha.put(card, card.getAlpha());
                            card.setAlpha(60);
                        }
                    }
                }
            }
            clearStoryCards(item, width, depth + 1);
        }
    }

    private static void clearInner(View v, int color, int remapped, int width, int depth) {
        if (!(v instanceof ViewGroup g) || depth > 8 || width <= 0) return;
        int c0 = color | 0xFF000000;
        int c1 = remapped | 0xFF000000;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getWidth() < width * 0.80f) continue;
            Drawable bg = ch.getBackground();
            int c = fillColor(bg);
            // List rows (Collaborators) keep a pressed-state list whose resting state is the fill.
            if (c == 0 && bg instanceof android.graphics.drawable.StateListDrawable sl) c = fillColor(sl.getCurrent());
            if (c != 0 && Color.alpha(c) > 0) {
                int opaque = c | 0xFF000000;
                boolean group = ch instanceof ViewGroup && !ch.isClickable() && ch.getWidth() < width
                        && ch.getHeight() < g.getHeight() && ch.getBackgroundTintList() == null
                        && ch.getHeight() >= 96 * ch.getResources().getDisplayMetrics().density
                        && Color.alpha(c) >= 230 && neutralNear(c, c0)
                        && (bg instanceof GradientDrawable || bg instanceof ColorDrawable);
                if (group || (ch.getWidth() >= width * 0.9f && sameSurface(opaque, c0, c1))) {
                    if (!clearedInner.containsKey(ch)) clearedInner.put(ch, ch.getBackground());
                    ch.setBackground(null);
                    if (!clearedLogged) {
                        clearedLogged = true;
                        ModuleLog.line(TAG + "cleared inner fill on " + name(ch));
                    }
                }
            }
            clearInner(ch, color, remapped, width, depth + 1);
        }
    }

    /**
     * A fill that paints as the sheet's own surface: the same colour, or (with a custom theme)
     * another surface colour only a shade away. The Collaborators list rows use a slightly
     * different background than the sheet, which stayed solid under the glass.
     */
    private static boolean sameSurface(int opaque, int c0, int c1) {
        if (opaque == c0 || opaque == c1) return true;
        if (IgThemeEngine.isActive()) {
            try {
                int r = IgColorRemapEngine.remap(opaque) | 0xFF000000;
                if (r == c1 || close(r, c1)) return true;
            } catch (Throwable ignored) {}
        }
        return close(opaque, c0) || nearSurface(opaque, c0) || nearSurface(opaque, c1);
    }

    /** Grey-ish and only a shade lighter or darker than the sheet: a list surface, not content. */
    private static boolean nearSurface(int c, int sheet) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        int sr = Color.red(sheet), sg = Color.green(sheet), sb = Color.blue(sheet);
        if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 40) return false;
        if (Math.max(sr, Math.max(sg, sb)) - Math.min(sr, Math.min(sg, sb)) > 40) return false;
        return Math.abs(GlassLook.luminance(c) - GlassLook.luminance(sheet)) < 0.06f;
    }

    private static boolean close(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) <= 6 && Math.abs(Color.green(a) - Color.green(b)) <= 6
                && Math.abs(Color.blue(a) - Color.blue(b)) <= 6;
    }

    private static final class SavedSearchPill {
        final Drawable original;
        final android.content.res.ColorStateList tint;
        final Drawable applied;
        SavedSearchPill(Drawable original, android.content.res.ColorStateList tint, Drawable applied) {
            this.original = original;
            this.tint = tint;
            this.applied = applied;
        }
    }

    private static final Map<View, SavedSearchPill> styledSearchPills = new WeakHashMap<>();
    private static final Map<android.widget.TextView, android.content.res.ColorStateList> savedHintColors = new WeakHashMap<>();
    private static final Set<View> clippedLists = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<View, Integer> trackedFooterLists = new WeakHashMap<>();

    /** True when {@code v} lives inside an active glass sheet or Story Creator asset picker. */
    static boolean isInsideGlassSheet(View v) {
        if (!on() || v == null) return false;
        android.view.ViewParent p = v.getParent();
        for (int i = 0; i < 16 && p instanceof View pv; i++, p = pv.getParent()) {
            if (pv.getBackground() instanceof SheetGlass) return true;
            int id = pv.getId();
            if ((assetPickerId != 0 && id == assetPickerId) || (sheetId != 0 && id == sheetId)) return true;
        }
        return false;
    }

    /** True when {@code v} lives inside Story Creator's {@code asset_picker} (Stickers / Music). */
    static boolean isInsideAssetPicker(View v) {
        if (!on() || v == null || assetPickerId == 0) return false;
        android.view.ViewParent p = v.getParent();
        for (int i = 0; i < 16 && p instanceof View pv; i++, p = pv.getParent()) {
            if (pv.getId() == assetPickerId) return true;
        }
        return false;
    }

    /**
     * Applies the unified etched-in-glass search pill to search bars inside any glass sheet
     * (Mention picker, Stickers picker, Music picker, Share sheet, etc.) and strips opaque neutral
     * wrappers around them so no grey or AMOLED box sits over the glass.
     */
    static void styleSearchBars(View v, int sheetColor, int width, int depth, boolean insideStyledRow) {
        if (!(v instanceof ViewGroup g) || depth > 12 || width <= 0) return;
        float density = v.getResources().getDisplayMetrics().density;
        boolean dark = GlassLook.luminance(sheetColor | 0xFF000000) < 0.5f;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            int id = ch.getId();
            boolean isWrapper = (searchBarContainerId != 0 && id == searchBarContainerId)
                    || (searchBarRowId != 0 && id == searchBarRowId)
                    || (assetSearchInputRowId != 0 && id == assetSearchInputRowId)
                    || ch.getClass().getSimpleName().equals("IgdsInlineSearchBox");
            if (isWrapper && ch.getBackground() != null && !(ch.getBackground() instanceof SheetGlass)) {
                if (!clearedInner.containsKey(ch)) clearedInner.put(ch, ch.getBackground());
                ch.setBackground(null);
            }
            boolean isRow = (searchRowId != 0 && id == searchRowId);
            boolean isEditPill = (rowSearchEditId != 0 && id == rowSearchEditId)
                    || (searchEditId != 0 && id == searchEditId)
                    || (searchBoxId != 0 && id == searchBoxId);
            boolean pillSized = ch.getWidth() >= width * 0.55f
                    && ch.getHeight() >= Math.round(26f * density)
                    && ch.getHeight() <= Math.round(64f * density);
            boolean styledHere = insideStyledRow;
            if (!insideStyledRow && pillSized && (isRow || isEditPill)) {
                applyGlassSearchPill(ch, density, dark);
                styledHere = true;
            } else if (insideStyledRow && isEditPill) {
                if (ch.getBackground() != null) {
                    SavedSearchPill existing = styledSearchPills.get(ch);
                    if (existing == null || ch.getBackground() != existing.applied) {
                        if (!clearedInner.containsKey(ch)) clearedInner.put(ch, ch.getBackground());
                        ch.setBackground(null);
                        ch.setBackgroundTintList(null);
                    }
                }
                if (dark) liftSearchHint(ch);
            }
            styleSearchBars(ch, sheetColor, width, depth + 1, styledHere);
        }
    }

    private static void applyGlassSearchPill(View v, float density, boolean dark) {
        SavedSearchPill saved = styledSearchPills.get(v);
        if (saved == null || v.getBackground() != saved.applied) {
            Drawable orig = saved != null ? saved.original : v.getBackground();
            android.content.res.ColorStateList origTint = saved != null ? saved.tint : v.getBackgroundTintList();
            Drawable pill = GlassLook.glassSearchPill(density, dark, v.getHeight() / 2f);
            styledSearchPills.put(v, new SavedSearchPill(orig, origTint, pill));
            v.setBackgroundTintList(null);
            v.setBackground(pill);
        }
        if (dark) liftSearchHint(v);
    }

    private static void liftSearchHint(View v) {
        if (v instanceof android.widget.TextView tv) {
            if (!savedHintColors.containsKey(tv)) savedHintColors.put(tv, tv.getHintTextColors());
            tv.setHintTextColor(0xC2FFFFFF);
            Drawable[] cds = tv.getCompoundDrawablesRelative();
            for (Drawable d : cds) {
                if (d != null) d.mutate().setTint(0xC2FFFFFF);
            }
        } else if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) liftSearchHint(g.getChildAt(i));
        }
    }

    /**
     * Softens opaque full-width selected rows inside Story Creator {@code asset_picker}
     * (e.g. a clicked Music track {@code track_container}) into a translucent glass selection highlight
     * so tapping a song never reverts the row into an opaque grey strip.
     */
    static void styleAssetPickerRows(View v, int sheetColor, int width, int depth) {
        if (!(v instanceof ViewGroup g) || depth > 18 || width <= 0) return;
        float density = v.getResources().getDisplayMetrics().density;
        boolean dark = GlassLook.luminance(sheetColor | 0xFF000000) < 0.5f;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            boolean isTrack = trackContainerId != 0 && ch.getId() == trackContainerId;
            boolean rowSized = ch.getWidth() >= width * 0.85f
                    && ch.getHeight() >= Math.round(40f * density)
                    && ch.getHeight() <= Math.round(110f * density);
            Drawable bg = ch.getBackground();
            if ((isTrack || rowSized) && bg != null && !(bg instanceof SheetGlass)
                    && !styledSearchPills.containsKey(ch)) {
                Drawable shape = shapeOf(bg);
                int c = fillColor(shape);
                if (c == 0) c = GlassMenuHook.sampleColor(bg, Math.max(32, ch.getWidth()), Math.max(32, ch.getHeight()));
                if (c != 0 && Color.alpha(c) >= 180 && neutralNear(c, ANY_NEUTRAL)
                        && GlassLook.luminance(c | 0xFF000000) < 0.25f) {
                    bg.mutate();
                    shape = shapeOf(bg);
                    int glassHighlight = dark ? 0x26FFFFFF : 0x16000000;
                    if (shape instanceof GradientDrawable gd) {
                        if (!bubbleOriginal.containsKey(gd)) bubbleOriginal.put(gd, c);
                        gd.setColor(glassHighlight);
                    } else if (shape instanceof ColorDrawable cd) {
                        if (!bubbleOriginal.containsKey(cd)) bubbleOriginal.put(cd, c);
                        cd.setColor(glassHighlight);
                    } else {
                        if (!bubbleAlpha.containsKey(bg)) bubbleAlpha.put(bg, bg.getAlpha());
                        if (bg.getAlpha() != 64) bg.setAlpha(64);
                    }
                }
            }
            styleAssetPickerRows(ch, sheetColor, width, depth + 1);
        }
    }

    /**
     * Prevents a scrolling list inside a glass sheet (e.g. collapsed Story Mention picker) from
     * painting rows behind overlapping sticky bottom footer controls whose opaque background was
     * cleared for glass continuity.
     */
    static void clipListsAboveFooters(View v, int sheetWidth, int depth) {
        if (!(v instanceof ViewGroup g) || depth > 8 || sheetWidth <= 0) return;
        float density = v.getResources().getDisplayMetrics().density;
        int n = g.getChildCount();
        for (int i = 0; i < n; i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            if (isScrollingList(ch) && ch.getWidth() >= sheetWidth * 0.85f
                    && ch.getHeight() >= Math.round(120f * density)) {
                updateListFooterClip(g, i, ch, sheetWidth);
                continue;
            }
            clipListsAboveFooters(ch, sheetWidth, depth + 1);
        }
    }

    private static void updateListFooterClip(ViewGroup parent, int listIndex, View list, int sheetWidth) {
        int clipBottom = overlappingFooterTop(parent, listIndex, list, sheetWidth);
        if (clipBottom > 0 && clipBottom < list.getHeight()) {
            Rect cur = list.getClipBounds();
            if (cur == null || cur.left != 0 || cur.top != 0
                    || cur.right != list.getWidth() || cur.bottom != clipBottom) {
                list.setClipBounds(new Rect(0, 0, list.getWidth(), clipBottom));
            }
            clippedLists.add(list);
            trackedFooterLists.put(list, sheetWidth);
        } else if (clippedLists.remove(list)) {
            list.setClipBounds(null);
        }
    }

    /** Refreshes footer-overlap clips each pre-draw while a sheet slides and translates its sticky footer. */
    static void syncClippedLists() {
        if (trackedFooterLists.isEmpty()) return;
        for (java.util.Iterator<Map.Entry<View, Integer>> it = trackedFooterLists.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<View, Integer> e = it.next();
            View list = e.getKey();
            if (list == null || !list.isAttachedToWindow()) { it.remove(); continue; }
            if (!list.isShown() || !(list.getParent() instanceof ViewGroup parent)) continue;
            int idx = parent.indexOfChild(list);
            if (idx >= 0) updateListFooterClip(parent, idx, list, e.getValue());
        }
    }

    private static boolean isScrollingList(View v) {
        return v instanceof android.widget.AbsListView
                || v.getClass().getSimpleName().endsWith("RecyclerView");
    }

    /**
     * Local Y inside {@code list} where the topmost overlapping bottom-anchored footer begins, or -1.
     * Accounts for {@link View#getTranslationY()} because collapsed sheets translate their sticky
     * footer upward over the full-height RecyclerView.
     */
    static int overlappingFooterTop(ViewGroup parent, int listIndex, View list, int sheetWidth) {
        int listHeight = list.getHeight();
        if (listHeight <= 0) return -1;
        float density = list.getResources().getDisplayMetrics().density;
        int listLayoutTop = list.getTop();
        int listTop = listLayoutTop + Math.round(list.getTranslationY());
        int listBottom = listTop + listHeight;
        int minVisualTop = listTop + Math.round(48f * density);
        int minTop = Integer.MAX_VALUE;
        for (int j = listIndex + 1; j < parent.getChildCount(); j++) {
            View s = parent.getChildAt(j);
            if (s.getVisibility() != View.VISIBLE || isScrollingList(s)) continue;
            int sh = s.getHeight();
            if (sh <= 0 || sh >= listHeight * 0.45f || s.getWidth() < sheetWidth * 0.85f) continue;
            // Only bottom-anchored footers (their layout position sits in the lower half of the list).
            if (s.getBottom() < listLayoutTop + listHeight / 2 || s.getBottom() > listLayoutTop + listHeight + 8) continue;
            int st = s.getTop() + Math.round(s.getTranslationY());
            int sb = st + sh;
            if (st >= minVisualTop && st < listBottom && sb <= listBottom + 8) {
                minTop = Math.min(minTop, st);
            }
        }
        return minTop == Integer.MAX_VALUE ? -1 : minTop - listTop;
    }

    /**
     * Glass bubbles: the search pill and the round buttons Instagram puts on a sheet (search row,
     * create group, share/copy link/add to story circles) keep their own opaque fill, which shows
     * as dark blobs on the glass. Neutral fills close to the sheet's colour become a see-through
     * pill with a rim, like the iOS app; coloured ones (WhatsApp, Meta AI) are left alone.
     */
    private static void bubbles(View v, int sheetColor, int width, int depth) {
        if (!(v instanceof ViewGroup g) || depth > 20 || width <= 0) return;
        float density = v.getResources().getDisplayMetrics().density;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            SavedSearchPill pill = styledSearchPills.get(ch);
            if (pill != null && ch.getBackground() == pill.applied) continue;
            Drawable bg = ch.getBackground();
            boolean isStickerTile = stickerCategoryTileId != 0 && ch.getId() == stickerCategoryTileId;
            float maxH = (isStickerTile ? 190f : 140f) * density;
            if (bg != null && ch.getWidth() > 0 && ch.getWidth() < width * 0.9f
                    && ch.getHeight() > 0 && ch.getHeight() <= maxH) {
                // Instagram's own drawable is kept and only recoloured (rows rebind it later, so a
                // swapped class could crash a cast and would lose WhatsApp/Meta AI colours).
                Drawable shape = bg instanceof android.graphics.drawable.StateListDrawable sl ? sl.getCurrent() : bg;
                if (shape instanceof android.graphics.drawable.RippleDrawable rd && rd.getNumberOfLayers() > 0) shape = rd.getDrawable(0);
                else if (shape instanceof android.graphics.drawable.LayerDrawable ld && ld.getNumberOfLayers() > 0) shape = ld.getDrawable(0);
                android.content.res.ColorStateList tint = ch.getBackgroundTintList();
                boolean filtered = tint != null || bg.getColorFilter() != null || shape.getColorFilter() != null;
                if (!filtered && bg instanceof android.graphics.drawable.LayerDrawable ld
                        && !(bg instanceof android.graphics.drawable.RippleDrawable) && ld.getNumberOfLayers() > 1) {
                    // Layered circles: every plain grey layer turns see-through, coloured ones stay.
                    for (int li = 1; li < ld.getNumberOfLayers(); li++) {
                        Drawable layer = ld.getDrawable(li);
                        if (layer instanceof GradientDrawable lg && lg.getColorFilter() == null) {
                            int lc = fillColor(lg);
                            if (lc != 0 && Color.alpha(lc) > 200 && neutralNear(lc, sheetColor)) {
                                bg.mutate();
                                lg = (GradientDrawable) ld.getDrawable(li);
                                if (!bubbleOriginal.containsKey(lg)) bubbleOriginal.put(lg, lc);
                                boolean dk = GlassLook.luminance(lc | 0xFF000000) < 0.5f;
                                lg.setColor(dk ? 0x1FFFFFFF : 0x14000000);
                            }
                        }
                    }
                }
                if (filtered || !(shape instanceof GradientDrawable || shape instanceof ColorDrawable)) {
                    sampledBubble(ch, bg, shape, sheetColor, density);
                } else {
                    int c = fillColor(shape);
                    if (c != 0 && Color.alpha(c) > 200 && neutralNear(c, sheetColor)) {
                        int col = c;
                        if (IgThemeEngine.isActive()) {
                            try { col = IgColorRemapEngine.remap(col); } catch (Throwable ignored) {}
                        }
                        boolean dark = GlassLook.luminance(col | 0xFF000000) < 0.5f;
                        // LayerDrawable.mutate() swaps its layers for fresh copies: look the shape up again.
                        Drawable before = shape;
                        bg.mutate();
                        shape = shapeOf(bg);
                        // Instagram keeps the old layer and colours it per row later (WhatsApp green,
                        // Meta AI): watched in syncBubbles() so the drawn copy follows.
                        if (before != shape && shape instanceof GradientDrawable) bubbleSource.put(shape, before);
                        if (!(shape instanceof GradientDrawable || shape instanceof ColorDrawable)) continue;
                        if (!bubbleOriginal.containsKey(shape)) bubbleOriginal.put(shape, c);
                        int glassFill = dark ? 0x1FFFFFFF : 0x14000000;
                        int rimColor = dark ? 0x40FFFFFF : 0x24000000;
                        int sw = Math.max(1, Math.round(density));
                        if (shape instanceof GradientDrawable gd) {
                            gd.setColor(glassFill);
                            gd.setStroke(sw, rimColor);
                        } else {
                            // A plain colour clipped to a round outline: the rim goes on as a foreground.
                            ((ColorDrawable) shape).setColor(glassFill);
                            if (ch.getForeground() == null) {
                                GradientDrawable rim = new GradientDrawable();
                                boolean round = Math.abs(ch.getWidth() - ch.getHeight()) < 4 * density;
                                if (round) rim.setShape(GradientDrawable.OVAL);
                                else rim.setCornerRadius(ch.getHeight() / 2f);
                                rim.setColor(Color.TRANSPARENT);
                                rim.setStroke(sw, rimColor);
                                ch.setForeground(rim);
                                bubbleRims.put(ch, rim);
                            }
                        }
                        if (!bubbleLogged) {
                            bubbleLogged = true;
                            ModuleLog.line(TAG + "glass bubble on " + name(ch));
                        }
                    } else if (bubbleRims.containsKey(ch) && ch.getForeground() == bubbleRims.get(ch)
                            && (c == 0 || Color.alpha(c) > 200)) {
                        // Instagram painted its own colour again (a recycled WhatsApp circle): no rim.
                        ch.setForeground(null);
                        bubbleRims.remove(ch);
                    }
                }
            }
            bubbles(ch, sheetColor, width, depth + 1);
        }
    }

    private static final Map<Drawable, Integer> bubbleAlpha = new WeakHashMap<>();
    /** Drawn layer copy -> the layer Instagram still holds and recolours. */
    private static final Map<Drawable, Drawable> bubbleSource = new WeakHashMap<>();

    /** Before each sheet frame: a layer Instagram coloured since (brand buttons) gets its colour back. */
    static void syncBubbles() {
        if (bubbleSource.isEmpty()) return;
        for (java.util.Map.Entry<Drawable, Drawable> e : new java.util.HashMap<>(bubbleSource).entrySet()) {
            Drawable drawn = e.getKey(), src = e.getValue();
            if (!(drawn instanceof GradientDrawable gd) || src == null) continue;
            int c = fillColor(src);
            if (c == 0 || Color.alpha(c) <= 200) continue;
            Integer orig = bubbleOriginal.get(drawn);
            if (orig != null && (c | 0xFF000000) == (orig | 0xFF000000)) continue;
            if (neutralNear(c, ANY_NEUTRAL) && orig != null
                    && Math.abs(GlassLook.luminance(c | 0xFF000000) - GlassLook.luminance(orig | 0xFF000000)) < 0.18f) continue;
            gd.setColor(c);
            gd.setStroke(0, 0);
            bubbleOriginal.remove(drawn);
            bubbleSource.remove(drawn);
        }
    }
    private static android.graphics.Bitmap probe;
    private static Canvas probeCanvas;

    /**
     * Bubbles whose colour comes from a tint or colour filter (the round share buttons: one
     * drawable, coloured per row). The colour is read by drawing it into a tiny bitmap; grey ones
     * are faded to see-through with a rim, coloured ones (WhatsApp, Meta AI) are put back.
     */
    private static void sampledBubble(View ch, Drawable bg, Drawable shape, int sheetColor, float density) {
        try {
            if (probe == null) {
                probe = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888);
                probeCanvas = new Canvas(probe);
            }
            Rect b = bg.getBounds();
            boolean restoreBounds = false;
            if (b.width() <= 0 || b.height() <= 0) {
                if (ch.getWidth() <= 0 || ch.getHeight() <= 0) return;
                b = new Rect(0, 0, ch.getWidth(), ch.getHeight());
                bg.setBounds(b);
                restoreBounds = true;
            }
            int oldAlpha = bg.getAlpha();
            probe.eraseColor(Color.TRANSPARENT);
            int save = probeCanvas.save();
            probeCanvas.scale(4f / b.width(), 4f / b.height());
            probeCanvas.translate(-b.left, -b.top);
            if (oldAlpha != 255) bg.setAlpha(255);
            bg.draw(probeCanvas);
            if (oldAlpha != 255) bg.setAlpha(oldAlpha);
            if (restoreBounds) bg.setBounds(0, 0, 0, 0);
            probeCanvas.restoreToCount(save);
            int c = probe.getPixel(2, 2);
            boolean ours = bubbleAlpha.containsKey(bg);
            if (Color.alpha(c) > 200 && neutralNear(c, sheetColor)) {
                if (!ours) bubbleAlpha.put(bg, oldAlpha);
                int col = c;
                if (IgThemeEngine.isActive()) {
                    try { col = IgColorRemapEngine.remap(col); } catch (Throwable ignored) {}
                }
                boolean dark = GlassLook.luminance(col | 0xFF000000) < 0.5f;
                if (bg.getAlpha() != 80) bg.setAlpha(80);
                addRim(ch, shape, density, dark);
                if (!bubbleLogged) {
                    bubbleLogged = true;
                    ModuleLog.line(TAG + "glass bubble on " + name(ch));
                }
            } else if (Color.alpha(c) > 200) {
                if (ours) { bg.setAlpha(bubbleAlpha.remove(bg)); }
                if (shape instanceof GradientDrawable gd && bubbleOriginal.containsKey(gd)) {
                    // Recoloured before Instagram tinted it (WhatsApp green): stock look again.
                    gd.setColor(bubbleOriginal.remove(gd));
                    gd.setStroke(0, 0);
                }
                if (bubbleRims.containsKey(ch) && ch.getForeground() == bubbleRims.get(ch)) {
                    ch.setForeground(null);
                    bubbleRims.remove(ch);
                }
            }
        } catch (Throwable t) {
            if (!bubbleFailLogged) {
                bubbleFailLogged = true;
                ModuleLog.error(TAG + "⚠️ bubble sample: " + t);
            }
        }
    }

    /** The drawable that paints the fill: current state, ripple content or first layer. */
    private static Drawable shapeOf(Drawable bg) {
        Drawable shape = bg instanceof android.graphics.drawable.StateListDrawable sl ? sl.getCurrent() : bg;
        if (shape instanceof android.graphics.drawable.RippleDrawable rd && rd.getNumberOfLayers() > 0) shape = rd.getDrawable(0);
        else if (shape instanceof android.graphics.drawable.LayerDrawable ld && ld.getNumberOfLayers() > 0) shape = ld.getDrawable(0);
        return shape;
    }

    private static void addRim(View ch, Drawable shape, float density, boolean dark) {
        if (ch.getForeground() != null) return;
        GradientDrawable rim = new GradientDrawable();
        boolean round = (shape instanceof GradientDrawable gd && gd.getShape() == GradientDrawable.OVAL)
                || Math.abs(ch.getWidth() - ch.getHeight()) < 4 * density;
        if (round) {
            rim.setShape(GradientDrawable.OVAL);
        } else {
            float rr = topRadius(shape, density);
            if (rr <= 0f) rr = ch.getHeight() > 56f * density ? 16f * density : ch.getHeight() / 2f;
            rim.setCornerRadius(rr);
        }
        rim.setColor(Color.TRANSPARENT);
        rim.setStroke(Math.max(1, Math.round(density)), dark ? 0x40FFFFFF : 0x24000000);
        ch.setForeground(rim);
        bubbleRims.put(ch, rim);
    }

    /** Puts Instagram's own colour back on every bubble, search pill and list clip we modified. */
    static void restoreBubbles() {
        for (java.util.Map.Entry<View, SavedSearchPill> e : new java.util.HashMap<>(styledSearchPills).entrySet()) {
            View v = e.getKey();
            SavedSearchPill saved = e.getValue();
            if (v != null && v.getBackground() == saved.applied) {
                v.setBackground(saved.original);
                v.setBackgroundTintList(saved.tint);
            }
        }
        styledSearchPills.clear();
        for (java.util.Map.Entry<android.widget.TextView, android.content.res.ColorStateList> e : new java.util.HashMap<>(savedHintColors).entrySet()) {
            if (e.getKey() != null && e.getValue() != null) e.getKey().setHintTextColor(e.getValue());
        }
        savedHintColors.clear();
        for (View list : new ArrayList<>(clippedLists)) {
            if (list != null) list.setClipBounds(null);
        }
        clippedLists.clear();
        trackedFooterLists.clear();
        for (java.util.Map.Entry<Drawable, Integer> e : new java.util.HashMap<>(bubbleOriginal).entrySet()) {
            Drawable d = e.getKey();
            if (d instanceof GradientDrawable gd) { gd.setColor(e.getValue()); gd.setStroke(0, 0); }
            else if (d instanceof ColorDrawable cd) cd.setColor(e.getValue());
        }
        for (java.util.Map.Entry<Drawable, Integer> e : new java.util.HashMap<>(bubbleAlpha).entrySet()) {
            if (e.getKey() != null) e.getKey().setAlpha(e.getValue());
        }
        bubbleAlpha.clear();
        for (java.util.Map.Entry<View, Drawable> e : new java.util.HashMap<>(bubbleRims).entrySet()) {
            if (e.getKey() != null && e.getKey().getForeground() == e.getValue()) e.getKey().setForeground(null);
        }
        bubbleRims.clear();
        bubbleOriginal.clear();
        bubbleSource.clear();
    }

    /** Any grey, however bright. */
    static final int ANY_NEUTRAL = 0x00ABCDEF;

    /** Grey-ish and within a small brightness step of the sheet: a surface, not a brand colour. */
    private static boolean neutralNear(int c, int sheet) {
        // Chroma, not saturation: Instagram's dark blue-grey surfaces (#10202b) are very
        // saturated in HSV terms yet plainly grey to the eye.
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 48) return false;
        if (sheet == ANY_NEUTRAL) return true;
        float d = Math.abs(GlassLook.luminance(c | 0xFF000000) - GlassLook.luminance(sheet | 0xFF000000));
        return d < 0.18f;
    }

    private static void dump(View v, int width, int depth, StringBuilder sb) {
        if (!(v instanceof ViewGroup g) || depth > 8 || sb.length() > 1500) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch.getWidth() < width * 0.9f) continue;
            Drawable bg = ch.getBackground();
            if (bg != null) {
                int c = fillColor(bg);
                sb.append(' ').append(depth).append(':').append(name(ch)).append('=')
                        .append(c != 0 ? "#" + Integer.toHexString(c) : bg.getClass().getSimpleName());
            }
            dump(ch, width, depth + 1, sb);
        }
    }

    /** First full-width descendant with an opaque plain fill, in a breadth-first order. */
    private static View findFill(View root, int width, int unused) {
        if (width <= 0) return null;
        List<View> level = new ArrayList<>();
        level.add(root);
        for (int depth = 0; depth < 8 && !level.isEmpty(); depth++) {
            List<View> next = new ArrayList<>();
            for (View v : level) {
                if (!(v instanceof ViewGroup g)) continue;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View ch = g.getChildAt(i);
                    if (ch.getVisibility() != View.VISIBLE || ch.getWidth() < width * 0.9f) continue;
                    if (ch.getTop() > ch.getResources().getDisplayMetrics().density * 48) continue;
                    Drawable bg = ch.getBackground();
                    if (bg instanceof SheetGlass) return ch;
                    int c = fillColor(bg);
                    if (c != 0 && Color.alpha(c) == 255) return ch;
                    next.add(ch);
                }
            }
            level = next;
        }
        return null;
    }

    private static void tree(View v, int depth, StringBuilder sb) {
        if (depth > 7 || sb.length() > 2500) return;
        Drawable bg = v.getBackground();
        sb.append(' ').append(depth).append(':').append(v.getClass().getSimpleName()).append('/').append(name(v))
                .append('[').append(v.getWidth()).append('x').append(v.getHeight()).append('@').append(v.getTop()).append(']');
        if (bg != null) {
            int c = fillColor(bg);
            sb.append('=').append(c != 0 ? "#" + Integer.toHexString(c) : bg.getClass().getSimpleName());
        }
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) tree(g.getChildAt(i), depth + 1, sb);
    }

    private static void collectChain(View v, List<View> out, int depth) {
        if (depth > 6) return;
        int id = v.getId();
        if (depth > 0) for (int cid : chainIds) if (cid != 0 && cid == id) { out.add(v); break; }
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) collectChain(g.getChildAt(i), out, depth + 1);
    }

    private static String name(View v) {
        try { return v.getResources().getResourceEntryName(v.getId()); } catch (Throwable t) { return v.getClass().getSimpleName(); }
    }

    private static int fillColor(Drawable d) {
        if (d instanceof ColorDrawable cd) return cd.getColor();
        if (d instanceof GradientDrawable gd && gd.getColor() != null) return gd.getColor().getDefaultColor();
        return 0;
    }

    private static float topRadius(Drawable d, float density) {
        if (d instanceof GradientDrawable gd) {
            try {
                float[] radii = gd.getCornerRadii();
                if (radii != null && radii.length > 0) return radii[0];
            } catch (Throwable ignored) {}
            try { if (gd.getCornerRadius() > 0) return gd.getCornerRadius(); } catch (Throwable ignored) {}
        }
        return 0f;
    }

    /** Glass background of one bottom sheet, wired live to {@link GlassConfig.Surface#SHEETS}. */
    static final class SheetGlass extends Drawable {
        WeakReference<View> popupPage;
        private boolean enabled() { return popupPage == null ? GlassSheetHook.on() : (GlassMenuHook.on() || GlassSheetHook.on()); }
        final int color;
        private final WeakReference<View> host;
        private final float radius, density;
        private final Drawable original;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final int[] loc = new int[2];
        private final int[] other = new int[2];
        private final SheetBackdrop backdrop = new SheetBackdrop();
        private Object clipNode, blurNode, lensShader;
        private int effectKey = Integer.MIN_VALUE;
        private boolean drawing, wasShown;
        private int drawnX = Integer.MIN_VALUE, drawnY = Integer.MIN_VALUE;
        private int drawnW = -1, drawnH = -1;
        private long lastLayoutRefreshAt;
        private final Runnable settle;

        SheetGlass(View host, int color, float radius, Drawable original, float density) {
            this.host = new WeakReference<>(host);
            this.color = color;
            this.radius = radius;
            this.original = original;
            this.density = density;
            this.settle = () -> {
                View v = this.host.get();
                if (v != null && on() && v.getBackground() == this && v.isAttachedToWindow() && v.isShown()) {
                    v.invalidate();
                }
            };
            GlassLive.register(host, () -> {
                effectKey = Integer.MIN_VALUE;
                View v = this.host.get();
                if (!on()) {
                    for (java.util.Map.Entry<View, Drawable> e : new java.util.HashMap<>(clearedInner).entrySet()) {
                        if (e.getKey() != null && e.getKey().getBackground() == null) e.getKey().setBackground(e.getValue());
                    }
                    clearedInner.clear();
                    restoreBubbles();
                    if (v != null && v.getBackground() == this) v.setBackground(original);
                    return;
                }
                if (v != null && v.isAttachedToWindow()) v.invalidate();
            });
        }

        private long lastAssetSweepAt;

        void follow(View v) {
            final GlassLook.Damage damage = new GlassLook.Damage();
            android.view.ViewTreeObserver.OnPreDrawListener pre = () -> {
                if (on()) {
                    try { syncBubbles(); } catch (Throwable t) { ModuleLog.errorOnce(TAG + "⚠️ bubbles sync: " + t); }
                    try { syncClippedLists(); } catch (Throwable ignored) {}
                    boolean isAsset = assetPickerId != 0 && v.getId() == assetPickerId;
                    if (isAsset && v.isShown()) {
                        if (!(v.getBackground() instanceof SheetGlass)) v.setBackground(this);
                        long now = SystemClock.uptimeMillis();
                        if (now - lastAssetSweepAt >= 180 && v.getWidth() > 0) {
                            lastAssetSweepAt = now;
                            try {
                                int remapped = color;
                                if (IgThemeEngine.isActive()) {
                                    try { remapped = IgColorRemapEngine.remap(color); } catch (Throwable ignored) {}
                                }
                                int w = v.getWidth();
                                clearInner(v, color, remapped, w, 0);
                                styleSearchBars(v, remapped, w, 0, false);
                                styleAssetPickerRows(v, remapped, w, 0);
                                bubbles(v, remapped, w, 0);
                            } catch (Throwable ignored) {}
                        }
                    }
                }
                if (on() && v.getBackground() == this) {
                    boolean shown = v.isShown();
                    if (shown) {
                        v.getLocationInWindow(other);
                        int w = v.getWidth(), h = v.getHeight();
                        if (!wasShown || other[0] != drawnX || other[1] != drawnY || w != drawnW || h != drawnH) {
                            wasShown = true;
                            v.invalidate();
                            // Re-record once after slide/shrink/fade animations finish settling.
                            v.removeCallbacks(settle);
                            v.postDelayed(settle, 260);
                        } else if (damage.due(v)) {
                            v.invalidate();
                        }
                    } else if (wasShown) {
                        wasShown = false;
                        v.removeCallbacks(settle);
                    }
                }
                return true;
            };
            v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) { view.getViewTreeObserver().addOnPreDrawListener(pre); }
                @Override public void onViewDetachedFromWindow(View view) {
                    view.getViewTreeObserver().removeOnPreDrawListener(pre);
                    view.removeCallbacks(settle);
                    wasShown = false;
                }
            });
            if (v.isAttachedToWindow()) v.getViewTreeObserver().addOnPreDrawListener(pre);
        }

        /** Called on activity resume so returning from a profile refreshes the blurred backdrop. */
        void refresh(View v) {
            if (!v.isAttachedToWindow() || !v.isShown()) return;
            v.invalidate();
            v.removeCallbacks(settle);
            v.postDelayed(settle, 260);
        }

        /** Called on host layout changes (e.g. fragment push/pop) to catch backdrop transitions. */
        void onLayoutChanged(View v) {
            long now = SystemClock.uptimeMillis();
            if (now - lastLayoutRefreshAt < 400) return;
            lastLayoutRefreshAt = now;
            v.removeCallbacks(settle);
            v.postDelayed(settle, 260);
        }

        @Override
        protected void onBoundsChange(Rect b) {
            if (original != null) original.setBounds(b);
        }

        @Override
        public void draw(Canvas c) {
            View v = host.get();
            Rect b = getBounds();
            if (!enabled() || v == null || b.isEmpty() || drawing || !c.isHardwareAccelerated()) {
                if (!softwareLogged && on() && v != null && !b.isEmpty() && !drawing) {
                    softwareLogged = true;
                    ModuleLog.line(TAG + "sheet drawn without glass: canvas not hardware accelerated");
                }
                if (original != null) original.draw(c);
                return;
            }
            int base = color;
            if (IgThemeEngine.isActive()) {
                try { base = IgColorRemapEngine.remap(base); } catch (Throwable ignored) {}
            }
            GlassConfig.Params p = GlassConfig.resolve(GlassConfig.Surface.SHEETS);
            boolean dark = GlassLook.luminance(base) < 0.5f;
            int tintRgb = GlassLook.resolveTintColor(base, dark, p);
            boolean solidStyle = p.style == GlassConfig.Style.SOLID;

            rect.set(b);
            if (popupPage == null) rect.bottom += radius;

            v.getLocationInWindow(loc);
            drawnX = loc[0];
            drawnY = loc[1];
            drawnW = v.getWidth();
            drawnH = v.getHeight();

            boolean blurred = false;
            if (!solidStyle && GlassLook.needsBackdrop(p)) {
                drawing = true;
                try {
                    blurred = blur(c, b, v, base | 0xFF000000, p);
                } catch (Throwable t) {
                    blurred = false;
                    if (!blurFailLogged) {
                        blurFailLogged = true;
                        StackTraceElement[] st = t.getStackTrace();
                        ModuleLog.error(TAG + "⚠️ sheet blur failed, drawn without glass: " + t
                                + (st.length > 0 ? " at " + st[0] : ""));
                    }
                } finally {
                    drawing = false;
                }
                if (!blurred) {
                    if (original != null) original.draw(c);
                    return;
                }
            } else {
                blurred = true;
            }

            // Text sits on sheets: keep gentle readability lift for Liquid/Frosted while honoring 0..100%.
            if (!solidStyle && GlassLook.usesLens(p)) return;   // the lens pass drew it all
            float a = Math.min(solidStyle ? 1f : 0.95f, p.tintAlpha(dark, !solidStyle) + GlassLook.textLift(p));
            fill.setColor((tintRgb & 0x00FFFFFF) | (Math.round(255 * a) << 24));
            int save = c.save();
            c.clipRect(b);
            c.drawRoundRect(rect, radius, radius, fill);
            if (p.glassGlow > 0 && !solidStyle) {
                GlassLook.glow(c, rect, Math.max(radius, 1f), density, dark, p);
            }
            if (p.edgeHighlight > 0) {
                GlassLook.rim(c, rect, Math.max(radius, 1f), density, dark, p);
            }
            c.restoreToCount(save);
        }

        @android.annotation.TargetApi(31)
        private boolean blur(Canvas c, Rect b, View v, int opaque, GlassConfig.Params p) {
            if (clipNode == null) {
                clipNode = new RenderNode("ie_sheet_clip");
                blurNode = new RenderNode("ie_sheet_blur");
            }
            RenderNode clip = (RenderNode) clipNode;
            RenderNode blur = (RenderNode) blurNode;
            boolean lens = GlassLook.usesLens(p);
            int w = b.width(), h = b.height();
            int m = lens ? Math.round(GlassLook.MARGIN_DP * density) : 0;
            int key = (p.effectFingerprint() * 31) ^ (lens ? 1 : 0);
            int under = popupPage == null ? Math.round(radius) : 0;
            boolean moved = false;
            if (lens) {
                try {
                    if (lensShader == null) lensShader = GlassLook.newLens();
                    moved = GlassLook.setUniforms(lensShader, m, w, h + under, Math.max(radius, 1f), density, p,
                            GlassLook.wash(opaque, GlassLook.luminance(opaque) < 0.5f, p, 0, GlassLook.textLift(p)), false);
                } catch (Throwable t) {
                    GlassLook.broken = true;
                    ModuleLog.error(TAG + "⚠️ lens: " + t);
                    return false;
                }
            }
            if (key != effectKey || moved) {
                try {
                    // Add a subtle readability boost over nav bar blur for dense comment text unless blur=0.
                    float blurDp = p.blur > 0 ? Math.min(36f, p.blurDp() + (p.style == GlassConfig.Style.CLEAR ? 2f : 8f)) : 0f;
                    blur.setRenderEffect(GlassLook.effect(blurDp * density, p, lens ? lensShader : null));
                } catch (Throwable t) {
                    GlassLook.broken = true;
                    ModuleLog.error(TAG + "⚠️ lens: " + t);
                    return false;
                }
                effectKey = key;
            }
            int bw = w + 2 * m, bh = h + 2 * m;
            v.getLocationInWindow(loc);
            drawnX = loc[0];
            drawnY = loc[1];
            drawnW = v.getWidth();
            drawnH = v.getHeight();
            float ox = loc[0] + b.left - m, oy = loc[1] + b.top - m;

            blur.setPosition(0, 0, bw, bh);
            GlassLook.sawTextureVideo = false;
            RecordingCanvas rc = blur.beginRecording(bw, bh);
            try {
                rc.drawColor(opaque);
                if (popupPage == null) {
                    GlassLook.drawBehindPath(rc, v, ox, oy, bw, bh, other, backdrop);
                } else {
                    // Different windows have independent origins. Use screen space for both.
                    View page = popupPage.get();
                    if (page == null || !page.isAttachedToWindow() || page.getRootView() == v.getRootView()) return false;
                    v.getLocationOnScreen(loc);
                    page.getLocationOnScreen(other);
                    rc.translate(other[0] - loc[0] - b.left + m - page.getScrollX(),
                            other[1] - loc[1] - b.top + m - page.getScrollY());
                    GlassLook.drawSkippingVideo(rc, page);
                }
            } finally {
                blur.endRecording();
            }
            clip.setPosition(b.left, b.top, b.right, b.bottom);
            Outline o = new Outline();
            o.setRoundRect(0, 0, w, h + under, radius);
            clip.setOutline(o);
            clip.setClipToOutline(true);
            RecordingCanvas cc = clip.beginRecording(w, h);
            try {
                if (m != 0) cc.translate(-m, -m);
                cc.drawRenderNode(blur);
            } finally {
                clip.endRecording();
            }
            c.drawRenderNode(clip);
            // A video playing in a TextureView behind the sheet: the blur only repaints when the
            // sheet redraws, so keep redrawing while it's there or the sheet shows a frozen frame.
            if (GlassLook.sawTextureVideo) {
                GlassLook.sawTextureVideo = false;
                v.postInvalidateOnAnimation();
                if (!loggedLiveVideo) {
                    loggedLiveVideo = true;
                    ModuleLog.line(TAG + "video behind the sheet: redrawing the blur every frame");
                }
            }
            return true;
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Keeps sheet blur consistent over Reels and videos:
     *  - skips the sheet's own {@code background_dimmer} so it doesn't blacken the glass;
     *  - when a Reel is shrunk into the top preview for the comments sheet, draws the active Reel's
     *    cover full-bleed across the Reels backdrop so the glass sheet doesn't blur empty black;
     *  - when a full-screen Reel or feed video plays on a skipped SurfaceView with its cover hidden,
     *    paints the sibling cover drawable so the sheet still has real content to blur.
     */
    static GlassLook.BackdropIntercept videoCoverIntercept() {
        return new SheetBackdrop();
    }

    static final class SheetBackdrop implements GlassLook.BackdropIntercept {
        private final Rect tmpRect = new Rect();

        @Override
        public boolean skipSibling(View s) {
            return dimmerId != 0 && s.getId() == dimmerId;
        }

        @Override
        public boolean drawGroupContent(Canvas rc, ViewGroup g) {
            int id = g.getId();
            if (clipsVideoId != 0 && ((rootClipsId != 0 && id == rootClipsId)
                    || (clipsPagerId != 0 && id == clipsPagerId))) {
                View vidBox = findActiveVideoBox(g, 0);
                if (vidBox != null && vidBox.getParent() instanceof ViewGroup box) {
                    ImageView cover = findCoverImageView(box, vidBox);
                    Drawable cached = cacheCover(vidBox, cover);
                    float effScale = effectiveScaleX(vidBox, g);
                    if (effScale < 0.95f) {
                        if (drawCoverFullBleed(rc, cover, cached, g.getWidth(), g.getHeight())) {
                            return true;
                        }
                    }
                }
                return false;
            }
            int count = g.getChildCount();
            if (count >= 2 && count <= 24) {
                View vidChild = findDirectVideoChild(g);
                if (vidChild != null) {
                    ImageView cover = findCoverImageView(g, vidChild);
                    Drawable cached = cacheCover(vidChild, cover);
                    boolean hidden = cover == null || cover.getVisibility() != View.VISIBLE || cover.getAlpha() < 0.95f;
                    if (hidden) {
                        int save = rc.save();
                        rc.translate(vidChild.getLeft(), vidChild.getTop());
                        drawCoverFullBleed(rc, cover, cached, vidChild.getWidth(), vidChild.getHeight());
                        rc.restoreToCount(save);
                    }
                }
            }
            return false;
        }

        private View findActiveReelMedia(View clips) {
            if (!(clips instanceof ViewGroup g)) return null;
            View transformed = findTransformedDescendant(g, clips.getWidth(), clips.getHeight(), 0);
            if (transformed != null) return transformed;
            View best = null;
            long bestArea = 0;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getVisibility() != View.VISIBLE || ch.getAlpha() <= 0.01f
                        || ch.getWidth() < clips.getWidth() * .85f || ch.getHeight() < clips.getHeight() * .50f) continue;
                if (ch.getGlobalVisibleRect(tmpRect)) {
                    long area = (long) tmpRect.width() * tmpRect.height();
                    if (area > bestArea) {
                        bestArea = area;
                        best = ch;
                    }
                }
            }
            return best;
        }

        private View findTransformedDescendant(View v, int w, int h, int depth) {
            if (depth > 14 || v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0.01f
                    || v.getWidth() < w * .85f || v.getHeight() < h * .50f) return null;
            if (depth > 0 && !(v instanceof SurfaceView)) {
                float sx = v.getScaleX(), sy = v.getScaleY();
                if ((sx >= .25f && sx < .9999f && Math.abs(sx - sy) <= .025f)
                        || (v.getTranslationY() < -12f && Math.abs(v.getTranslationX()) <= w * .20f)) {
                    return v;
                }
            }
            if (!(v instanceof ViewGroup g)) return null;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findTransformedDescendant(g.getChildAt(i), w, h, depth + 1);
                if (found != null) return found;
            }
            return null;
        }

        private View findActiveVideoBox(View v, int depth) {
            if (depth > 20 || v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0.01f
                    || v.getWidth() <= 0 || v.getHeight() <= 0) return null;
            if (v.getId() == clipsVideoId) {
                return v.getGlobalVisibleRect(tmpRect) ? v : null;
            }
            if (!(v instanceof ViewGroup g)) return null;
            View best = null;
            long bestArea = 0;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = findActiveVideoBox(g.getChildAt(i), depth + 1);
                if (found != null && found.getGlobalVisibleRect(tmpRect)) {
                    long area = (long) tmpRect.width() * tmpRect.height();
                    if (area > bestArea) {
                        bestArea = area;
                        best = found;
                    }
                }
            }
            return best;
        }

        private static float effectiveScaleX(View v, View stopAt) {
            float sx = 1f;
            for (View cur = v; cur != null && cur != stopAt;
                 cur = cur.getParent() instanceof View pv ? pv : null) {
                sx *= Math.abs(cur.getScaleX());
            }
            return sx;
        }

        private static View findDirectVideoChild(ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c.getVisibility() != View.VISIBLE || c.getWidth() <= 0 || c.getHeight() <= 0) continue;
                if ((clipsVideoId != 0 && c.getId() == clipsVideoId) || hasSurfaceChild(c, 0)) return c;
            }
            return null;
        }

        private static boolean hasSurfaceChild(View v, int depth) {
            if (v instanceof SurfaceView) return true;
            if (depth >= 2 || !(v instanceof ViewGroup g)) return false;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch.getVisibility() == View.VISIBLE && hasSurfaceChild(ch, depth + 1)) return true;
            }
            return false;
        }

        private static ImageView findCoverImageView(ViewGroup box, View vidChild) {
            int minW = vidChild.getWidth() / 2;
            int minH = vidChild.getHeight() / 2;
            ImageView best = null;
            long bestArea = -1;
            ImageView fallback = null;
            for (int i = 0; i < box.getChildCount(); i++) {
                View sib = box.getChildAt(i);
                if (sib == vidChild || !(sib instanceof ImageView iv)) continue;
                Drawable d = iv.getDrawable();
                if (d == null) continue;
                long area = (long) iv.getWidth() * iv.getHeight();
                if (iv.getWidth() >= minW && iv.getHeight() >= minH && area > bestArea) {
                    bestArea = area;
                    best = iv;
                } else if (fallback == null && iv.getWidth() == 0 && iv.getHeight() == 0
                        && !d.getClass().getSimpleName().contains("Keyframes")) {
                    fallback = iv;
                }
            }
            return best != null ? best : fallback;
        }

        private static Drawable cacheCover(View key, ImageView cover) {
            Drawable d = cover != null ? cover.getDrawable() : null;
            if (d != null) {
                coverCache.put(key, new WeakReference<>(d));
                return d;
            }
            WeakReference<Drawable> ref = coverCache.get(key);
            return ref != null ? ref.get() : null;
        }

        private static boolean drawCoverFullBleed(Canvas rc, ImageView cover, Drawable cached,
                                                  int targetW, int targetH) {
            if (targetW <= 0 || targetH <= 0) return false;
            if (cover != null && cover.getDrawable() != null && cover.getWidth() > 0 && cover.getHeight() > 0) {
                int cw = cover.getWidth(), ch = cover.getHeight();
                float s = Math.max(targetW / (float) cw, targetH / (float) ch);
                int save = rc.save();
                try {
                    rc.clipRect(0, 0, targetW, targetH);
                    rc.translate((targetW - cw * s) * 0.5f, (targetH - ch * s) * 0.5f);
                    rc.scale(s, s);
                    cover.draw(rc);
                    return true;
                } catch (Throwable ignored) {
                    return false;
                } finally {
                    rc.restoreToCount(save);
                }
            }
            Drawable d = cover != null && cover.getDrawable() != null ? cover.getDrawable() : cached;
            if (d == null) return false;
            Rect old = d.copyBounds();
            int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
            int save = rc.save();
            try {
                rc.clipRect(0, 0, targetW, targetH);
                if (iw > 0 && ih > 0) {
                    float s = Math.max(targetW / (float) iw, targetH / (float) ih);
                    int dw = Math.round(iw * s), dh = Math.round(ih * s);
                    int dx = (targetW - dw) / 2, dy = (targetH - dh) / 2;
                    d.setBounds(dx, dy, dx + dw, dy + dh);
                } else {
                    d.setBounds(0, 0, targetW, targetH);
                }
                d.draw(rc);
                return true;
            } catch (Throwable ignored) {
                return false;
            } finally {
                d.setBounds(old);
                rc.restoreToCount(save);
            }
        }
    }

    private static boolean loggedLiveVideo;
}
