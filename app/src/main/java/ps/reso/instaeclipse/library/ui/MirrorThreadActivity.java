package ps.reso.instaeclipse.library.ui;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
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
 * One saved conversation, whole, from the offline mirror: every stored message in order, with
 * the library's local copies for media. Needs no network; media without a local copy falls back to
 * its CDN URL, which loads only online.
 */
public final class MirrorThreadActivity extends Activity {
    static final String HOST = "com.instagram.android";
    private static final String LOCAL = "ie.local";

    private WebView web;
    private final Map<String, LibraryItem> copies = new HashMap<>();
    private String account, thread;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        account = getIntent().getStringExtra(ConversationGalleryProvider.ACCOUNT);
        thread = getIntent().getStringExtra(ConversationGalleryProvider.THREAD);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread)) {
            finish();
            return;
        }
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return local(request.getUrl());
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true; // links (shared posts) never navigate away from the saved conversation
            }
        });
        setContentView(web);
        setTitle(R.string.mirror_title);
        MediaLibraryActivity.IO.execute(this::load);
    }

    private void load() {
        String html;
        try {
            MessageMirror mirror = MessageMirrorRuntime.get(this);
            List<MessageMirror.Row> rows = mirror.thread(account, thread);
            String title = mirror.title(account, thread);
            Map<String, String> names = names(mirror.participants(account, thread));
            indexCopies();
            List<JSONObject> messages = new ArrayList<>(rows.size());
            for (MessageMirror.Row row : rows) {
                if (row.json == null) continue;
                try {
                    messages.add(new JSONObject(row.json));
                } catch (JSONException ignored) {
                    // A damaged row is skipped; the rest of the conversation stays readable.
                }
            }
            if (title == null || title.isEmpty()) title = getString(R.string.mirror_title);
            html = messages.isEmpty()
                    ? "<p style=\"font:16px sans-serif;padding:24px\">" + getString(R.string.mirror_thread_empty) + "</p>"
                    : ChatExportHook.offlinePage(title, messages, account, names, this::mediaFor);
            String pageTitle = title;
            runOnUiThread(() -> setTitle(pageTitle));
        } catch (IOException | RuntimeException failure) {
            html = "<p style=\"font:16px sans-serif;padding:24px\">" + failure.getClass().getSimpleName() + "</p>";
        }
        String page = html;
        runOnUiThread(() -> {
            if (!isDestroyed()) web.loadDataWithBaseURL("https://" + LOCAL + "/", page, "text/html", "utf-8", null);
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
                // A carousel shows its first slide; the gallery keeps every slide.
                if (part < 0 || key.endsWith(":0") || !copies.containsKey(message)) copies.put(message, item);
            }
        } catch (IOException | RuntimeException unavailable) {
            // No library: media falls back to CDN URLs.
        }
    }

    /** {src, kind}: the local copy when the library has one, else Instagram's URL. */
    private String[] mediaFor(JSONObject message) {
        LibraryItem copy = copies.get(message.optString("item_id", ""));
        if (copy != null) {
            return new String[] {"https://" + LOCAL + "/m/" + copy.uuid, copy.isVideo() ? "video" : "photo"};
        }
        String[] remote = ChatExportHook.mediaOf(message);
        return remote == null || !remote[0].startsWith("https://") ? null : new String[] {remote[0], remote[1]};
    }

    private WebResourceResponse local(Uri uri) {
        if (!LOCAL.equals(uri.getHost()) || uri.getPath() == null || !uri.getPath().startsWith("/m/")) return null;
        String uuid = uri.getLastPathSegment();
        try {
            MediaLibrary library = MediaLibraryRuntime.get(this);
            LibraryItem item = library.get(uuid);
            // Only copies of this conversation are served.
            if (item == null || !account.equals(item.accountKey) || !thread.equals(item.threadKey)
                    || !item.isAvailable()) return null;
            return new WebResourceResponse(item.mimeType, null, new FileInputStream(library.fileOf(item)));
        } catch (IOException | RuntimeException unavailable) {
            return null;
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
            // Unknown names show the sender id.
        }
        return names;
    }

    @Override protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
