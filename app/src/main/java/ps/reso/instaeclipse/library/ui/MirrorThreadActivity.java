package ps.reso.instaeclipse.library.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.library.android.ConversationGalleryProvider;
import ps.reso.instaeclipse.library.android.MediaLibraryRuntime;
import ps.reso.instaeclipse.library.android.MessageMirrorRuntime;
import ps.reso.instaeclipse.library.core.ImportRequest;
import ps.reso.instaeclipse.library.core.LibraryItem;
import ps.reso.instaeclipse.library.core.MediaLibrary;
import ps.reso.instaeclipse.library.core.MessageMirror;
import ps.reso.instaeclipse.mods.ghost.ChatExportHook;

/**
 * One saved conversation from the offline mirror, as a virtualized list read page by page from
 * SQLite (newest first, keyset on the order index): a conversation of any length opens at once and
 * only the rows near the screen exist. Nothing here touches the network: media shows the library's
 * local copy or says it is not stored on this device.
 */
public final class MirrorThreadActivity extends Activity {
    static final String HOST = "com.instagram.android";
    private static final int PAGE = 200;

    private String account, thread;
    private final List<MessageMirror.Row> rows = new ArrayList<>();
    private final Map<String, LibraryItem> copies = new HashMap<>();
    private Map<String, String> names = new HashMap<>();
    private MessageMirror.Cursor cursor;
    private boolean loading, exhausted;
    private Adapter adapter;
    private RecyclerView list;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        account = getIntent().getStringExtra(ConversationGalleryProvider.ACCOUNT);
        thread = getIntent().getStringExtra(ConversationGalleryProvider.THREAD);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread)) {
            finish();
            return;
        }
        setTitle(R.string.mirror_title);
        FrameLayout root = new FrameLayout(this);
        list = new RecyclerView(this);
        LinearLayoutManager layout = new LinearLayoutManager(this, RecyclerView.VERTICAL, true); // newest at the bottom
        list.setLayoutManager(layout);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if (layout.findLastVisibleItemPosition() >= rows.size() - 40) loadMore();
            }
        });
        status = new TextView(this);
        status.setPadding(48, 48, 48, 48);
        status.setGravity(Gravity.CENTER);
        root.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        MediaLibraryActivity.IO.execute(this::prepare);
    }

    /** Title, names and the library's copies of this conversation (one query), then the first page. */
    private void prepare() {
        try {
            MessageMirror mirror = MessageMirrorRuntime.get(this);
            String title = mirror.title(account, thread);
            Map<String, String> known = names(mirror.participants(account, thread));
            indexCopies();
            runOnUiThread(() -> {
                if (title != null && !title.isEmpty()) setTitle(title);
                names = known;
                loadMore();
            });
        } catch (IOException | RuntimeException failure) {
            runOnUiThread(() -> status.setText(failure.getClass().getSimpleName()));
        }
    }

    private void loadMore() {
        if (loading || exhausted) return;
        loading = true;
        MessageMirror.Cursor from = cursor;
        MediaLibraryActivity.IO.execute(() -> {
            List<MessageMirror.Row> page;
            try {
                page = MessageMirrorRuntime.get(this).olderPage(account, thread, from, PAGE);
            } catch (IOException | RuntimeException failure) {
                page = new ArrayList<>();
            }
            List<MessageMirror.Row> loaded = page;
            runOnUiThread(() -> {
                loading = false;
                if (isDestroyed()) return;
                if (loaded.isEmpty()) {
                    exhausted = true;
                    if (rows.isEmpty()) status.setText(R.string.mirror_thread_empty);
                    return;
                }
                status.setVisibility(View.GONE);
                int start = rows.size();
                rows.addAll(loaded);
                cursor = MessageMirror.Cursor.of(loaded.get(loaded.size() - 1));
                if (loaded.size() < PAGE) exhausted = true;
                adapter.notifyItemRangeInserted(start, loaded.size());
            });
        });
    }

    private void indexCopies() {
        try {
            MediaLibrary library = MediaLibraryRuntime.get(this);
            for (LibraryItem item : library.listChat(HOST, account, thread)) {
                if (!item.isAvailable() || item.messageKey == null) continue;
                String key = item.messageKey;
                int part = key.indexOf(':');
                String message = part < 0 ? key : key.substring(0, part);
                // A carousel shows its first slide here; the gallery keeps every slide.
                if (part < 0 || key.endsWith(":0") || !copies.containsKey(message)) copies.put(message, item);
            }
        } catch (IOException | RuntimeException unavailable) {
            // No library: media rows say they are not stored on this device.
        }
    }

    private static Map<String, String> names(String json) {
        Map<String, String> names = new HashMap<>();
        if (json == null) return names;
        try {
            JSONObject object = new JSONObject(json);
            for (Iterator<String> it = object.keys(); it.hasNext(); ) {
                String id = it.next();
                names.put(id, object.optString(id, id));
            }
        } catch (JSONException ignored) {
            // Unknown names show nothing but the bubble side.
        }
        return names;
    }

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.mirror_delete);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != 1) return super.onOptionsItemSelected(item);
        new AlertDialog.Builder(this)
                .setMessage(R.string.mirror_delete)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> MediaLibraryActivity.IO.execute(() -> {
                    try {
                        MessageMirrorRuntime.get(this).deleteThread(account, thread);
                    } catch (IOException | RuntimeException ignored) {
                        // Nothing deleted: the conversation stays listed.
                    }
                    runOnUiThread(() -> {
                        ps.reso.instaeclipse.utils.toast.IeToast.makeText(this, R.string.mirror_deleted, Toast.LENGTH_SHORT).show();
                        finish();
                    });
                }))
                .show();
        return true;
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout bubble;
        final TextView sender, quote, body, reactions, footer;
        final ImageView media;

        Holder(LinearLayout row, LinearLayout bubble, TextView sender, TextView quote, ImageView media,
               TextView body, TextView reactions, TextView footer) {
            super(row);
            this.bubble = bubble; this.sender = sender; this.quote = quote; this.media = media;
            this.body = body; this.reactions = reactions; this.footer = footer;
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        private final DateFormat format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);

        @Override public int getItemCount() { return rows.size(); }

        private int dp(int v) {
            return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
        }

        private TextView text(float sp, int color) {
            TextView t = new TextView(MirrorThreadActivity.this);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            t.setTextColor(color);
            return t;
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout row = new LinearLayout(MirrorThreadActivity.this);
            row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setPadding(dp(8), dp(3), dp(8), dp(3));
            LinearLayout bubble = new LinearLayout(MirrorThreadActivity.this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
            TextView sender = text(12, 0xff8e8e8e);
            TextView quote = text(13, 0xff8e8e8e);
            quote.setMaxLines(2);
            quote.setEllipsize(TextUtils.TruncateAt.END);
            ImageView media = new ImageView(MirrorThreadActivity.this);
            media.setAdjustViewBounds(true);
            media.setMaxHeight(dp(320));
            media.setScaleType(ImageView.ScaleType.FIT_CENTER);
            TextView body = text(15, Color.WHITE);
            body.setTextIsSelectable(true);
            TextView reactions = text(12, 0xffdddddd);
            TextView footer = text(11, 0xffaaaaaa);
            bubble.addView(sender);
            bubble.addView(quote);
            bubble.addView(media, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT));
            bubble.addView(body);
            bubble.addView(reactions);
            bubble.addView(footer);
            row.addView(bubble, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new Holder(row, bubble, sender, quote, media, body, reactions, footer);
        }

        @Override public void onBindViewHolder(Holder h, int position) {
            MessageMirror.Row r = rows.get(position);
            JSONObject json = null;
            try {
                if (r.json != null) json = new JSONObject(r.json);
            } catch (JSONException damaged) {
                json = null; // shown from the indexed columns below
            }
            boolean mine = account.equals(r.senderId);
            ((LinearLayout) h.itemView).setGravity(mine ? Gravity.END : Gravity.START);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(18));
            shape.setColor(mine ? 0xff3797f0 : 0xff262626);
            h.bubble.setBackground(shape);
            h.bubble.setAlpha(r.unsentAt > 0 ? 0.6f : 1f);

            String who = r.senderId == null ? null : names.get(r.senderId);
            h.sender.setVisibility(!mine && who != null ? View.VISIBLE : View.GONE);
            h.sender.setText(who);

            JSONObject replied = json == null ? null : json.optJSONObject("replied_to_message");
            h.quote.setVisibility(replied != null ? View.VISIBLE : View.GONE);
            if (replied != null) h.quote.setText("↪ " + ChatExportHook.describe(replied));

            String description = json != null ? ChatExportHook.describe(json)
                    : (r.text != null ? r.text : "[" + r.itemType + "]");
            if (!bindMedia(h, r, json)) description = description + "\n" + getString(R.string.mirror_not_local);
            h.body.setText(description);
            h.body.setVisibility(description.isEmpty() ? View.GONE : View.VISIBLE);

            String reacts = json == null ? "" : ChatExportHook.reactions(json, names);
            h.reactions.setVisibility(reacts.isEmpty() ? View.GONE : View.VISIBLE);
            h.reactions.setText(reacts);

            StringBuilder footer = new StringBuilder();
            if (r.timestampMicros > 0) footer.append(format.format(new Date(r.timestampMicros / 1000L)));
            if (r.editedAt > 0) footer.append(" · ").append(getString(R.string.mirror_edited));
            if (r.unsentAt > 0) footer.append(" · ").append(getString(R.string.mirror_unsent));
            h.footer.setText(footer);
        }

        /** False when the message holds media that is not stored on this device. */
        private boolean bindMedia(Holder h, MessageMirror.Row r, JSONObject json) {
            LibraryItem copy = copies.get(r.itemId);
            boolean hasMedia = copy != null || (json != null && ChatExportHook.mediaOf(json) != null);
            Glide.with(MirrorThreadActivity.this).clear(h.media);
            h.media.setOnClickListener(null);
            if (!hasMedia) {
                h.media.setVisibility(View.GONE);
                return true;
            }
            h.media.setVisibility(View.VISIBLE);
            if (copy == null) {
                // Never fetched from the network here: offline is offline.
                h.media.setImageDrawable(null);
                h.media.setVisibility(View.GONE);
                return false;
            }
            try {
                Glide.with(MirrorThreadActivity.this).load(MediaLibraryRuntime.get(MirrorThreadActivity.this).fileOf(copy))
                        .into(h.media);
            } catch (IOException | RuntimeException unavailable) {
                h.media.setVisibility(View.GONE);
                return false;
            }
            h.media.setOnClickListener(v -> {
                ArrayList<String> ids = new ArrayList<>();
                ids.add(copy.uuid);
                startActivity(new Intent(MirrorThreadActivity.this, LibraryViewerActivity.class)
                        .putStringArrayListExtra(LibraryViewerActivity.EXTRA_IDS, ids)
                        .putExtra(LibraryViewerActivity.EXTRA_INDEX, 0));
            });
            return true;
        }
    }
}
