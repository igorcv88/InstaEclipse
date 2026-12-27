package ps.reso.instaeclipse.mods.ghost;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import org.luckypray.dexkit.DexKitBridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.CurrentThreadTracker;
import ps.reso.instaeclipse.utils.ghost.LocalReadState.Receipt;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.ui.ResIds;

/**
 * Draws {@link SeenReceiptMark} beside the newest received message of the open chat while "Hide DM
 * seen" is on. The state comes from {@link LocalReadKeeper}, that is from the answer of Instagram's
 * server to the receipt itself, never from the user having replied.
 *
 * <p>The mark is an overlay of the chat's list, so it takes no touches and no room from the
 * messages. It finds its message by id in both kinds of chat: Compose ({@link ComposeChatRows}) and
 * RecyclerView ({@code id/message_list}).
 */
public final class SeenReceiptIndicator {
    private static final String TAG = "(InstaEclipse | SeenReceipt) ";
    private static final float EDGE_DP = 8f, FOOT_DP = 3f;
    private static final Map<View, Marks> CHATS = new WeakHashMap<>();
    private static Handler search;
    private static boolean installed;

    private SeenReceiptIndicator() {}

    static boolean enabled() { return FeatureFlags.isGhostSeen && FeatureFlags.seenReceiptIndicator; }

    public static void install(DexKitBridge bridge, ClassLoader loader) {
        if (installed) return;
        installed = true;
        boolean compose = ComposeChatRows.install(bridge, loader);
        CurrentThreadTracker.install(loader);
        CurrentThreadTracker.addScreenListener(screen -> { if (enabled()) attach(screen, 0); });
        LocalReadKeeper.addListener(SeenReceiptIndicator::refresh);
        ModuleLog.line(TAG + "✅ ready, compose rows=" + compose);
    }

    /** The settings or a receipt changed. Main thread. */
    public static void refresh() {
        for (View chat : new ArrayList<>(CHATS.keySet())) chat.invalidate();
        android.app.Activity activity = ps.reso.instaeclipse.utils.ghost.CurrentConversation.foreground();
        if (enabled() && activity != null && activity.getWindow() != null) attach(activity.getWindow().getDecorView(), 10);
    }

    /** The chat's list appears shortly after its screen. */
    private static void attach(View screen, int tries) {
        View chat = ComposeChatRows.hostIn(screen);
        boolean compose = chat != null;
        if (chat == null) {
            int id = ResIds.id(screen.getContext(), "message_list");
            View list = id == 0 ? null : screen.findViewById(id);
            if (list instanceof ViewGroup && list.isShown() && list.getWidth() > 0 && list.getHeight() > 0) chat = list;
        }
        if (chat == null) {
            if (search == null) search = new Handler(Looper.getMainLooper());
            search.removeCallbacksAndMessages(null);
            if (tries < 10) search.postDelayed(() -> attach(screen, tries + 1), 300);
            return;
        }
        if (!CHATS.containsKey(chat)) CHATS.put(chat, new Marks(chat, compose));
        chat.invalidate();
    }

    private static final class Marks extends Drawable
            implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private final java.lang.ref.WeakReference<View> chat;
        private final boolean compose;
        private final SeenReceiptMark mark;
        private final float dp;
        /** The message the mark belongs to, and where its row is. */
        private String item;
        private float top, bottom;
        private boolean visible, logged;

        Marks(View chat, boolean compose) {
            // CHATS holds this by the view: a strong reference back would keep every closed chat.
            this.chat = new java.lang.ref.WeakReference<>(chat);
            this.compose = compose;
            Context context = chat.getContext();
            // Not the activity: the mark would keep it.
            Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            dp = context.getResources().getDisplayMetrics().density;
            boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            mark = new SeenReceiptMark(dp, dp * context.getResources().getConfiguration().fontScale, dark, receipt -> label(app, receipt));
            chat.getOverlay().add(this);
            chat.addOnAttachStateChangeListener(this);
            if (chat.isAttachedToWindow()) onViewAttachedToWindow(chat);
        }

        @Override public void onViewAttachedToWindow(View v) { v.getViewTreeObserver().addOnPreDrawListener(this); }
        @Override public void onViewDetachedFromWindow(View v) { v.getViewTreeObserver().removeOnPreDrawListener(this); }

        @Override
        public boolean onPreDraw() {
            View host = chat.get();
            if (host == null) return true;
            float oldTop = top, oldBottom = bottom;
            boolean wasVisible = visible;
            visible = enabled() && host.isShown() && find(host);
            boolean changed = false;
            if (visible) {
                Receipt now = LocalReadKeeper.receiptOf(item);
                // Already confirmed when the chat opens: no news. Held is worth a word each time.
                boolean quiet = mark.state() == Receipt.NONE && now == Receipt.SENT;
                changed = mark.set(now, SystemClock.uptimeMillis(), quiet);
                if (!logged) {
                    logged = true;
                    ModuleLog.line(TAG + "shown in a " + (compose ? "Compose" : "RecyclerView") + " chat: " + now);
                }
            }
            if (changed || visible != wasVisible || visible && (oldTop != top || oldBottom != bottom)) {
                // The overlay is drawn in the scrolled space of its view.
                setBounds(host.getScrollX(), host.getScrollY(), host.getScrollX() + host.getWidth(), host.getScrollY() + host.getHeight());
                invalidateSelf();
            }
            return true;
        }

        /** The row of the newest read message, when it is on screen. */
        private boolean find(View host) {
            UnsentMessageResolver resolver = UnsentMessageResolver.current();
            if (resolver == null) return false;
            if (compose) {
                List<ComposeChatRows.Row> rows = ComposeChatRows.rows(host, message -> tracked(resolver.identityOf(message)));
                if (rows.isEmpty()) return false;
                ComposeChatRows.Row row = rows.get(rows.size() - 1);
                return at(resolver.identityOf(row.message), row.top, row.bottom, host);
            }
            ViewGroup list = (ViewGroup) host;
            for (int i = list.getChildCount() - 1; i >= 0; i--) {
                View row = list.getChildAt(i);
                Object message = UnsentMarkerHook.messageOfRow(row);
                String id = message == null ? null : resolver.identityOf(message);
                if (tracked(id)) return at(id, row.getY(), row.getY() + row.getHeight(), host);
            }
            return false;
        }

        private static boolean tracked(String id) { return id != null && LocalReadKeeper.receiptOf(id) != Receipt.NONE; }

        private boolean at(String id, float rowTop, float rowBottom, View host) {
            if (rowBottom <= 0 || rowTop >= host.getHeight()) return false;
            if (item != null && !item.equals(id)) mark.set(Receipt.NONE, 0, true); // a newer message: starts over
            item = id;
            top = rowTop;
            bottom = rowBottom;
            return true;
        }

        @Override
        public void draw(Canvas canvas) {
            View host = chat.get();
            if (host == null || !visible) return;
            boolean rtl = host.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float x = getBounds().left + (rtl ? EDGE_DP * dp : getBounds().width() - EDGE_DP * dp);
            float size = SeenReceiptMark.SIZE_DP * dp;
            // At the foot of the row, like Instagram's own "Seen"; centred on a row not taller than the mark.
            float foot = bottom - top < size + 2 * FOOT_DP * dp ? (top + bottom + size) / 2f : bottom - FOOT_DP * dp;
            boolean[] moves = new boolean[1];
            IgColorRemapEngine.withBypass(() -> {
                moves[0] = mark.draw(canvas, x, getBounds().top + foot, rtl, SystemClock.uptimeMillis());
            });
            if (moves[0]) host.postInvalidateOnAnimation();
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static String label(Context context, Receipt receipt) {
        int id = switch (receipt) {
            case SENT -> R.string.ie_receipt_sent;
            case SENDING -> R.string.ie_receipt_sending;
            case FAILED -> R.string.ie_receipt_failed;
            default -> R.string.ie_receipt_held;
        };
        String text = I18n.t(context, id);
        return text == null ? "" : text;
    }
}
