package ps.reso.instaeclipse.utils.update;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;

/**
 * HTTPS access to the cosmetics folder (wallpapers, rings, scenes, packs) next to the hosted updates
 * (CONTENT_URL + "/cosmetics/"), through the update manager's client: same redirect checks,
 * timeouts and size caps, but only that one folder is allowed. Blocking: background threads only.
 */
public final class CosmeticsHttp {
    private CosmeticsHttp() {}

    /** Folder URL ending in "/", or "" when this build has no hosted source. */
    public static String base() { return UpdateSource.cosmeticsBase(); }

    public static boolean available() { return !base().isEmpty(); }

    /** https on the default port, no user info, inside the cosmetics folder, no ".." tricks. */
    public static boolean isAllowed(String url) {
        if (url == null) return false;
        try {
            URI u = new URI(url);
            if (!"https".equalsIgnoreCase(u.getScheme())) return false;
            if (u.getUserInfo() != null) return false;
            if (u.getPort() != -1 && u.getPort() != 443) return false;
            if (u.getRawQuery() != null || u.getRawFragment() != null) return false;
            return UpdateSource.inCosmetics(u);
        } catch (Exception e) {
            return false;
        }
    }

    /** Whole body of a small file (catalog, preview), at most {@code maxBytes}. */
    public static byte[] get(String url, int maxBytes) throws IOException {
        HttpURLConnection c = open(url);
        try {
            return UpdateHttp.readCapped(c.getInputStream(), maxBytes);
        } finally {
            c.disconnect();
        }
    }

    /** An open 200 response; the caller reads {@link HttpURLConnection#getInputStream()} and disconnects. */
    public static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = UpdateHttp.open(url, null, null, CosmeticsHttp::isAllowed);
        int code = c.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        return c;
    }
}
