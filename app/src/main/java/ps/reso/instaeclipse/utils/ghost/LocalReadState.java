package ps.reso.instaeclipse.utils.ghost;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the user has read on this phone while "Hide DM seen" kept it from the server, and how far
 * the server was really told. Pure state, no Android.
 *
 * <p>Instagram rebuilds its inbox from the server's answer, and the server still counts a held-back
 * message as unread: without this record every refresh turned a chat the user had read unread again.
 *
 * <p>Two marks per (account, thread): the newest message read here, and the newest one whose receipt
 * Instagram's server accepted. {@link Receipt} compares them. "Sending" and "failed" live in memory only.
 */
public final class LocalReadState {
    public enum Receipt {
        /** Nothing known about this message. */
        NONE,
        /** Read here, the other person was not told. */
        HELD,
        /** The request is on its way; no answer yet. */
        SENDING,
        /** The server answered the request without an error. */
        SENT,
        /** The server or the network refused it. */
        FAILED
    }

    /** A read thread: its newest read message, that message's sender, and the confirmed message (or null). */
    public record Read(String account, String thread, String item, String sender, String confirmed) {}

    static final int MAX_THREADS = 1000, MAX_VIEWED = 3000;
    /** Instagram can drop a queued receipt without calling back: then it counts as held again. */
    static final long SENDING_MS = 60_000L;

    private static final class Mark {
        String account, thread, item, sender, confirmed, pending;
        long pendingUntil;
        boolean failed;
    }

    private final LinkedHashMap<String, Mark> threads = new LinkedHashMap<>();
    /** Newest read message -> its thread's key: a chat row is recognised by its message alone. */
    private final Map<String, String> byItem = new HashMap<>();
    private final Map<String, Integer> accounts = new HashMap<>();
    private final LinkedHashSet<String> viewed = new LinkedHashSet<>();

    /** "account|thread", or null when a part can't be an id. */
    public static String key(String account, String thread) {
        return valid(account) && valid(thread) ? account + "|" + thread : null;
    }

    private static String key(String account, String thread, String item) {
        String key = key(account, thread);
        return key == null || !valid(item) ? null : key + "|" + item;
    }

    private static boolean valid(String part) {
        if (part == null || part.isEmpty() || part.length() > 128) return false;
        for (int i = 0; i < part.length(); i++) {
            char c = part.charAt(i);
            if (c == '|' || c <= ' ') return false;
        }
        return true;
    }

    private static boolean number(String id) {
        for (int i = 0; i < id.length(); i++) if (id.charAt(i) < '0' || id.charAt(i) > '9') return false;
        return !id.isEmpty();
    }

    /** True when reading {@code mark} covers {@code item}. Ids that are not numbers have no order: only the same one does. */
    static boolean covers(String mark, String item) {
        if (mark == null || item == null) return false;
        if (mark.equals(item)) return true;
        return number(mark) && number(item) && GhostPolicy.isNewerItemId(mark, item);
    }

    /** The user saw everything up to {@code item}. @return true when that is new. */
    public synchronized boolean read(String account, String thread, String item, String sender) {
        String key = key(account, thread);
        // A message of the user's own is no received message to acknowledge.
        if (key == null || !valid(item) || item.startsWith("local_") || !valid(sender) || account.equals(sender)) return false;
        Mark mark = threads.get(key);
        if (mark != null && covers(mark.item, item)) return false;
        if (mark == null) {
            mark = new Mark();
            mark.account = account;
            mark.thread = thread;
            accounts.merge(account, 1, Integer::sum);
        } else {
            threads.remove(key); // newest use last
            byItem.remove(mark.item);
        }
        mark.item = item;
        mark.sender = sender;
        mark.failed = false;
        threads.put(key, mark);
        byItem.put(item, key);
        if (threads.size() > MAX_THREADS) forget(threads.keySet().iterator().next());
        return true;
    }

    private void forget(String key) {
        Mark gone = threads.remove(key);
        if (gone == null) return;
        byItem.remove(gone.item);
        accounts.computeIfPresent(gone.account, (a, n) -> n > 1 ? n - 1 : null);
    }

    /** Cheap first question for hooks that run often. */
    public synchronized boolean knows(String account) { return account != null && accounts.containsKey(account); }

    public synchronized boolean hasRead(String account, String thread, String item) {
        String key = key(account, thread);
        Mark mark = key == null ? null : threads.get(key);
        return mark != null && covers(mark.item, item);
    }

    /** The receipt for {@code item} was handed to Instagram's queue. */
    public synchronized void sending(String account, String thread, String item, long nowMs) {
        String key = key(account, thread);
        Mark mark = key == null ? null : threads.get(key);
        if (mark == null || !valid(item)) return;
        mark.pending = item;
        mark.pendingUntil = nowMs + SENDING_MS;
        mark.failed = false;
    }

    /** The server's answer for {@code item}. @return true when the confirmed mark moved. */
    public synchronized boolean answered(String account, String thread, String item, boolean accepted) {
        String key = key(account, thread);
        Mark mark = key == null ? null : threads.get(key);
        if (mark == null || !valid(item)) return false;
        if (covers(item, mark.pending)) mark.pending = null;
        if (!accepted) {
            mark.failed = !covers(mark.confirmed, mark.item);
            return false;
        }
        mark.failed = false;
        if (covers(mark.confirmed, item)) return false;
        mark.confirmed = item;
        return true;
    }

    /** The receipt of the thread whose newest read message is {@code item}; NONE for any other message. */
    public synchronized Receipt receiptOf(String item, long nowMs) {
        String key = item == null ? null : byItem.get(item);
        Mark mark = key == null ? null : threads.get(key);
        if (mark == null) return Receipt.NONE;
        if (covers(mark.confirmed, mark.item)) return Receipt.SENT;
        if (mark.pending != null && nowMs < mark.pendingUntil && covers(mark.pending, mark.item)) return Receipt.SENDING;
        return mark.failed ? Receipt.FAILED : Receipt.HELD;
    }

    /** The reads of {@code thread} the server was not told about, for every account that has one. */
    public synchronized List<Read> unsent(String thread) {
        List<Read> out = new ArrayList<>();
        for (Mark mark : threads.values())
            if (mark.thread.equals(thread) && !covers(mark.confirmed, mark.item)) out.add(copy(mark));
        return out;
    }

    /** The user opened this disappearing photo or video, or saw its kept copy. @return true when that is new. */
    public synchronized boolean view(String account, String thread, String item) {
        String key = key(account, thread, item);
        if (key == null || !viewed.add(key)) return false;
        Iterator<String> oldest = viewed.iterator();
        while (viewed.size() > MAX_VIEWED) { oldest.next(); oldest.remove(); }
        return true;
    }

    public synchronized boolean hasViewed(String account, String thread, String item) {
        String key = key(account, thread, item);
        return key != null && viewed.contains(key);
    }

    private static Read copy(Mark mark) {
        return new Read(mark.account, mark.thread, mark.item, mark.sender, mark.confirmed);
    }

    // ── Storage: one line per thread, one per viewed item; a damaged line is left out ──

    public synchronized List<String> saveThreads() {
        List<String> out = new ArrayList<>(threads.size());
        for (Mark m : threads.values())
            out.add(m.account + "|" + m.thread + "|" + m.item + "|" + m.sender + "|" + (m.confirmed == null ? "" : m.confirmed));
        return out;
    }

    public synchronized Set<String> saveViewed() { return new LinkedHashSet<>(viewed); }

    public synchronized void restore(Iterable<String> threadLines, Iterable<String> viewedLines) {
        for (String line : threadLines) {
            String[] p = line.split("\\|", -1);
            if (p.length != 5) continue;
            read(p[0], p[1], p[2], p[3]);
            if (!p[4].isEmpty() && hasRead(p[0], p[1], p[2])) answered(p[0], p[1], p[4], true);
        }
        for (String line : viewedLines) {
            String[] p = line.split("\\|", -1);
            if (p.length == 3) view(p[0], p[1], p[2]);
        }
    }
}
