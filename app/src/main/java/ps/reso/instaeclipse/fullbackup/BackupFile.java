package ps.reso.instaeclipse.fullbackup;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import ps.reso.instaeclipse.library.core.StreamingAead;

/**
 * The file of a full backup: a zip inside the library's password-encrypted container (AES-256-GCM in
 * chunks, key from the password with PBKDF2). Compressed first, then encrypted: the other way round
 * nothing would shrink. Everything is a stream, so memory doesn't depend on its size.
 *
 * <p>{@code manifest.json}, then {@code ig/...} and {@code app/...} as {@link SideBackup} writes
 * them, then {@code end.json}.</p>
 */
final class BackupFile {
    static final int VERSION = 1;
    static final String MANIFEST = "manifest.json", IG = "ig/", APP = "app/", END = "end.json";

    private BackupFile() { }

    static BackupZip create(OutputStream out, char[] password, BackupZip.Progress progress) throws IOException {
        return new BackupZip(new BufferedOutputStream(StreamingAead.encryptFull(out, password), 64 * 1024), false, progress);
    }

    /** What a file says about itself, after all of it was read. */
    static final class Info {
        JSONObject manifest, instagram, app;
        long entries;

        boolean hasInstagram() { return instagram != null; }
        long created() { return manifest.optLong("created"); }
    }

    interface Entries { void entry(String name, long time, InputStream in) throws IOException; }

    /**
     * Reads the file once, to its end. With {@code each} null nothing is done with it: that is how a
     * wrong password, a damaged or a cut-off file is found before anything on the phone changes.
     */
    static Info read(InputStream source, char[] password, Entries each) throws IOException {
        Info info = new Info();
        boolean ended = false;
        byte[] sink = new byte[64 * 1024];
        try (StreamingAead.DecryptingInputStream sealed =
                     StreamingAead.decryptFull(new BufferedInputStream(source, 64 * 1024), password)) {
            BufferedInputStream plain = new BufferedInputStream(sealed, 64 * 1024);
            ZipInputStream zip = new ZipInputStream(plain);
            for (ZipEntry e; (e = zip.getNextEntry()) != null; info.entries++) {
                String name = e.getName();
                if (info.manifest == null && !name.equals(MANIFEST)) throw new IOException("no manifest");
                if (name.equals(MANIFEST)) {
                    info.manifest = json(zip);
                    if (!"InstaEclipse".equals(info.manifest.optString("app")) || !"full".equals(info.manifest.optString("type"))) {
                        throw new IOException("not a full backup");
                    }
                    if (info.manifest.optInt("version") > VERSION) throw new NewerVersion();
                } else if (name.equals(END)) ended = true;
                else if (name.equals(IG + SideBackup.END)) info.instagram = json(zip);
                else if (name.equals(APP + SideBackup.END)) info.app = json(zip);
                else if (each != null) each.entry(name, e.getTime(), zip);
                // To the entry's end, which also checks it.
                //noinspection StatementWithEmptyBody
                while (zip.read(sink) > 0) { }
            }
            //noinspection StatementWithEmptyBody
            while (plain.read(sink) > 0) { }
            if (!ended || info.app == null || !sealed.isComplete()) throw new EOFException("cut off");
        } catch (JSONException e) {
            throw new IOException("damaged", e);
        }
        return info;
    }

    /** Made by a later InstaEclipse, in a way this one doesn't know. */
    static final class NewerVersion extends IOException { }

    static JSONObject json(InputStream in) throws IOException, JSONException {
        return new JSONObject(SideBackup.text(in));
    }

    static byte[] manifest(String appVersion, long now) throws IOException {
        try {
            return new JSONObject().put("app", "InstaEclipse").put("type", "full").put("version", VERSION)
                    .put("created", now).put("madeWith", appVersion).toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException impossible) { throw new IOException(impossible); }
    }
}
