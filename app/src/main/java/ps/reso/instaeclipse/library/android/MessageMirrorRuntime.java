package ps.reso.instaeclipse.library.android;

import android.content.Context;

import java.io.File;
import java.io.IOException;

import ps.reso.instaeclipse.library.core.MessageMirror;

/** The module process's single offline message mirror ({@code direct_mirror.db}). */
public final class MessageMirrorRuntime {
    private static volatile MessageMirror instance;

    private MessageMirrorRuntime() {}

    public static MessageMirror get(Context context) throws IOException {
        MessageMirror current = instance;
        if (current != null) return current;
        synchronized (MessageMirrorRuntime.class) {
            if (instance == null) {
                File database = context.getApplicationContext().getDatabasePath("direct_mirror.db");
                File parent = database.getParentFile();
                if (parent != null && !parent.mkdirs() && !parent.isDirectory()) {
                    throw new IOException("Could not create the mirror database directory");
                }
                instance = new MessageMirror(AndroidSql.open(database), System::currentTimeMillis);
            }
            return instance;
        }
    }

    public static boolean enabled(Context context) {
        return ps.reso.instaeclipse.utils.core.CommonUtils.companionCache(context)
                .getBoolean(MirrorContract.ENABLED, false);
    }
}
