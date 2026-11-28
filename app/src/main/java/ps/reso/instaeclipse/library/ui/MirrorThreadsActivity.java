package ps.reso.instaeclipse.library.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.library.android.ConversationGalleryProvider;
import ps.reso.instaeclipse.library.android.MessageMirrorRuntime;
import ps.reso.instaeclipse.library.core.MessageMirror;

/** Every conversation kept in the offline mirror, most recent first. */
public final class MirrorThreadsActivity extends Activity {
    private ListView list;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.mirror_title);
        list = new ListView(this);
        setContentView(list);
    }

    @Override protected void onResume() {
        super.onResume();
        MediaLibraryActivity.IO.execute(() -> {
            List<MessageMirror.ThreadSummary> threads;
            try {
                threads = MessageMirrorRuntime.get(this).threads();
            } catch (IOException | RuntimeException unavailable) {
                threads = new ArrayList<>();
            }
            List<MessageMirror.ThreadSummary> shown = threads;
            runOnUiThread(() -> show(shown));
        });
    }

    private void show(List<MessageMirror.ThreadSummary> threads) {
        if (isDestroyed()) return;
        if (threads.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setPadding(48, 48, 48, 48);
            empty.setText(R.string.mirror_empty);
            setContentView(empty);
            return;
        }
        setContentView(list);
        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        List<String> rows = new ArrayList<>(threads.size());
        for (MessageMirror.ThreadSummary t : threads) {
            String title = t.title != null && !t.title.isEmpty() ? t.title : t.threadKey;
            String last = t.lastText != null ? t.lastText : t.lastType;
            if (last != null && last.length() > 80) last = last.substring(0, 80) + "…";
            rows.add(title + "\n" + getString(R.string.mirror_count, (int) Math.min(Integer.MAX_VALUE, t.count))
                    + " · " + format.format(new Date(t.newestMicros / 1000L))
                    + (last == null ? "" : "\n" + last));
        }
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
        list.setOnItemClickListener((parent, view, position, id) -> {
            MessageMirror.ThreadSummary t = threads.get(position);
            startActivity(new Intent(this, MirrorThreadActivity.class)
                    .putExtra(ConversationGalleryProvider.ACCOUNT, t.accountKey)
                    .putExtra(ConversationGalleryProvider.THREAD, t.threadKey));
        });
    }
}
