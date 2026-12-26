package ps.reso.instaeclipse.mods.ghost;

import android.annotation.SuppressLint;
import android.app.Activity;

import ps.reso.instaeclipse.utils.core.IgNames;
import ps.reso.instaeclipse.library.android.DirectTrace;
import android.view.View;
import android.view.ViewGroup;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.StringTables;
import ps.reso.instaeclipse.utils.feature.FeatureCatalog;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.ghost.ThreadNames;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.ghost.UnsentEvents;
import ps.reso.instaeclipse.utils.ghost.UnsentMedia;
import ps.reso.instaeclipse.utils.ghost.UnsentNotifier;
import ps.reso.instaeclipse.utils.ghost.UnsentRetentionState;
import ps.reso.instaeclipse.mods.ui.UIHookManager;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;

/**
 * Unsent messages log (anti-unsend). GitHub issue #25.
 *
 * <p>When the other party unsends a DM (or you delete one), Instagram removes it locally through the
 * DirectThreadStore remove primitive (X/08ci.Glz(DirectThreadKey,String,String)V -> Gm0(...,boolean)V
 * on 452). Right before that runs, the message is looked up in its thread entry and its text is
 * saved to {@link ps.reso.instaeclipse.utils.ghost.UnsentLog}, read back by the "Unsent messages"
 * viewer and the in-thread button. Instagram then removes the message as usual.
 *
 * <p>History-only remains the default. Optional in-chat retention requires a verified different
 * sender in the removing store's account and a compatible reconcile binding. It is session-only;
 * own or unresolved deletions always keep Instagram's normal removal behavior.
 *
 * <p>Robustness: no obfuscated X.* names are hardcoded. The store is anchored by its "Posted
 * RemoveThreadEvent..." string; the thread entry class by its reconcile's "...deleted locally or
 * not" string. The message is matched by scanning its String fields for the removed id, and its
 * history is sourced exclusively from verified typed messages.
 */
public class KeepUnsentMessagesHook {

    private static final String[] STORE_ANCHORS = {
            "Posted RemoveThreadEvent with null thread_id for threadKey = ",
            "Entry should exist before function call"
    };
    private static final String RECONCILE_ANCHOR =
            " is not in cache, may need to double check if this message is deleted locally or not";
    private static final String DTK = "com.instagram.model.direct.DirectThreadKey";
    private static final String CACHE_KEY = "KeepUnsent_remove";
    private static final UnsentRetentionState retained = new UnsentRetentionState();
    private UnsentMessageResolver ownership;
    private boolean retentionReady;

    private static volatile Boolean markerShown;

    public static void onSettingsChanged() {
        if (!FeatureFlags.keepUnsentMessages || !FeatureFlags.keepUnsentInChat) retained.clear();
        // Redraw the "Unsent" marks only when their visibility actually flips (#222).
        boolean shown = UnsentMarkerHook.enabled();
        if (markerShown != null && markerShown != shown) UnsentMarkerHook.refreshVisible();
        markerShown = shown;
    }

    /** Extract the thread id string from a DirectThreadKey (first non-empty String field). */
    private static String threadIdOf(Object dtk) {
        if (dtk == null) return null;
        try {
            for (Class<?> c = dtk.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(c)) {
                    if (f.getType() != String.class || Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    Object v = f.get(dtk);
                    if (v instanceof String && !((String) v).isEmpty()) return (String) v;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Thread id of the DM thread currently in the foreground (set on thread open). Used by the
     *  in-thread unsent button to show only THIS chat's log. */
    public static volatile String currentThreadId = null;

    private static final ThreadLocal<Boolean> DELETING_FOR_ME = new ThreadLocal<>();
    private static final String DELETE_ANCHOR =
            "deleteMessages - attempting to delete message with null id or pending state";

    private static boolean userDeletedLocally() {
        return DELETING_FOR_ME.get() == Boolean.TRUE;
    }

    /** Instagram's own delete for you action removes through this method, so removals inside it are not unsends. */
    private static void hookLocalDelete(DexKitBridge bridge, ClassLoader classLoader) {
        XC_MethodHook mark = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) { DELETING_FOR_ME.set(Boolean.TRUE); }
            @Override protected void afterHookedMethod(MethodHookParam param) { DELETING_FOR_ME.remove(); }
        };
        try {
            List<Method> found = DexKitCache.isCacheValid() ? DexKitCache.loadMethods("KeepUnsent_localDelete", classLoader) : null;
            if (found == null || found.isEmpty()) {
                found = new java.util.ArrayList<>();
                for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create()
                        .matcher(MethodMatcher.create().usingStrings(DELETE_ANCHOR)))) {
                    found.add(md.getMethodInstance(classLoader));
                }
                if (!found.isEmpty()) DexKitCache.saveMethods("KeepUnsent_localDelete", found);
            }
            for (Method m : found) XposedBridge.hookMethod(m, mark);
            ModuleLog.line("(InstaEclipse | KeepUnsent) local delete hooked " + found.size());
        } catch (Throwable t) {
            ModuleLog.line("(InstaEclipse | KeepUnsent) local delete lookup failed: " + t.getMessage());
        }
    }

    public void install(DexKitBridge bridge, ClassLoader classLoader) {
        hookLocalDelete(bridge, classLoader);
        CurrentConversation.install(bridge, classLoader);
        ownership = UnsentMessageResolver.resolve(bridge, classLoader);
        if (ownership != null) {
            disappearing = DisappearingMark.resolve(bridge, classLoader, ownership.entryType(), ownership.messageType());
            retentionReady = hookReconcile(bridge, classLoader);
        }
        if (retentionReady) {
            hookEntryLookup();
            installMarker(bridge, classLoader);
            FeatureStatusTracker.setHooked("HideUnsentLabel");
        } else {
            FeatureStatusTracker.setBroken("HideUnsentLabel", "messages can't be kept in the chat on this Instagram version");
        }
        ModuleLog.line("(InstaEclipse | KeepUnsent) sender binding=" + (ownership != null)
                + "; optional in-chat binding=" + retentionReady);
        resolveEntryClass(bridge, classLoader);
        hookServerEvents(bridge, classLoader);
        hookRemovePrimitive(bridge, classLoader);
        hookCurrentThread(bridge, classLoader);
    }

    // ── What the server says was unsent ─────────────────────────────────────────
    private static final String DELTA_ANCHOR = "Failed to parse value as DirectMessage. op=";
    private static final String PUSH_ANCHOR = "direct_v2_delete_item";

    /** The message delta processor (add / replace / remove of /direct_v2/threads/T/items/I) and the delete push. */
    private static void hookServerEvents(DexKitBridge bridge, ClassLoader loader) {
        List<Method> deltas = methodsUsing(bridge, loader, "KeepUnsent_delta", DELTA_ANCHOR, null);
        for (Method m : deltas) XposedBridge.hookMethod(m, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!FeatureFlags.keepUnsentMessages) return;
                String[] removed = removedByDelta(param.args);
                if (removed != null) UnsentEvents.confirm(removed[0], removed[1], "delta");
            }
        });
        UnsentEvents.deltasBound = !deltas.isEmpty();
        List<Method> pushes = methodsUsing(bridge, loader, "KeepUnsent_push", PUSH_ANCHOR,
                "com.instagram.common.notifications.push.intf.PushChannelType");
        for (Method m : pushes) XposedBridge.hookMethod(m, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!FeatureFlags.keepUnsentMessages || param.args.length == 0 || param.args[0] == null) return;
                List<String> texts = strings(param.args[0]);
                if (!texts.contains(PUSH_ANCHOR)) return;
                for (String link : texts) {
                    String[] removed = UnsentEvents.pushedRemoval(PUSH_ANCHOR, link);
                    if (removed != null) { UnsentEvents.confirm(removed[0], removed[1], "push"); return; }
                }
            }
        });
        ModuleLog.line("(InstaEclipse | KeepUnsent) server unsend events: deltas=" + deltas.size() + " push=" + pushes.size());
    }

    /** [thread, item] when a delta removes a chat message: its op object holds "remove" and the item's path. */
    static String[] removedByDelta(Object[] args) {
        if (args == null) return null;
        for (Object arg : args) {
            if (arg == null || arg instanceof java.util.Map || arg instanceof List || arg instanceof String) continue;
            List<String> texts = strings(arg);
            if (!texts.contains("remove")) continue;
            for (String path : texts) {
                String[] removed = UnsentEvents.removedItem("remove", path);
                if (removed != null) return removed;
            }
        }
        return null;
    }

    private static List<String> strings(Object obj) {
        List<String> out = new java.util.ArrayList<>();
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() != String.class || Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(obj);
                    if (v != null) out.add((String) v);
                } catch (Throwable ignored) { }
            }
        return out;
    }

    private static List<Method> methodsUsing(DexKitBridge bridge, ClassLoader loader, String key, String anchor, String paramType) {
        List<Method> found = DexKitCache.isCacheValid() ? DexKitCache.loadMethods(key, loader) : null;
        if (found != null && !found.isEmpty()) return found;
        found = new java.util.ArrayList<>();
        try {
            List<MethodData> users = StringTables.withoutTables(DexKitQueryCache.findMethod(bridge, FindMethod.create()
                    .matcher(MethodMatcher.create().usingStrings(anchor))));
            if (users.isEmpty()) users = StringTables.findUsers(bridge, anchor);
            for (MethodData md : users) {
                try {
                    Method m = md.getMethodInstance(loader);
                    if (Modifier.isAbstract(m.getModifiers())) continue;
                    if (paramType != null) {
                        boolean has = false;
                        for (Class<?> p : m.getParameterTypes()) if (p.getName().equals(paramType)) has = true;
                        if (!has || m.getParameterTypes().length == 0 || m.getParameterTypes()[0].isPrimitive()) continue;
                    }
                    found.add(m);
                } catch (Throwable ignored) { }
            }
            if (!found.isEmpty()) DexKitCache.saveMethods(key, found);
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | KeepUnsent) " + key + " lookup failed");
        }
        return found;
    }

    /** Track the open thread: the (DirectThreadKey, boolean)->void "igThreadIgid" method fires
     *  when a thread becomes visible; stash its DirectThreadKey id. */
    private void hookCurrentThread(DexKitBridge bridge, ClassLoader classLoader) {
        // Version-proof source: the resumed thread fragment's DirectThreadKey. On IG 451 the
        // "igThreadIgid" string below no longer sits on a (DirectThreadKey, boolean) method.
        ps.reso.instaeclipse.utils.ghost.CurrentThreadTracker.install(classLoader);
        ps.reso.instaeclipse.utils.ghost.CurrentThreadTracker.addListener((activity, id) -> {
            currentThreadId = id;
            rememberThreadName(id, activity);
        });
        try {
            List<MethodData> methods = DexKitQueryCache.findMethod(bridge, FindMethod.create()
                    .matcher(MethodMatcher.create()
                            .usingStrings("igThreadIgid")
                            .paramTypes("com.instagram.model.direct.DirectThreadKey", "boolean")));
            XC_MethodHook hook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                    if (param.args.length > 0) {
                        String id = threadIdOf(param.args[0]);
                        Object flag = param.args.length > 1 ? param.args[1] : null;
                        // Only treat flag==true as "thread entered/visible" to avoid background sync
                        // overwriting the current thread with other threads' ids.
                        if (id != null && Boolean.TRUE.equals(flag)) {
                            currentThreadId = id;
                            rememberThreadName(id);
                        }
                    }
                }
            };
            int n = 0;
            for (MethodData md : methods) {
                try { XposedBridge.hookMethod(md.getMethodInstance(classLoader), hook); n++; }
                catch (Throwable ignored) {}
            }
            ModuleLog.line("(InstaEclipse | KeepUnsent) current-thread tracker hooked " + n + " method(s)");
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | KeepUnsent) ⚠️ current-thread tracker: " + t.getMessage());
        }
    }

    /** Resolve the open thread's display name (username) shortly after it becomes visible and
     *  persist it as threadId -> name, so the Unsent Messages folders can label chats by username
     *  instead of an opaque id. Posted with a delay so the thread header has laid out. */
    private static void rememberThreadName(final String threadId) {
        rememberThreadName(threadId, null);
    }

    /** @param host the activity hosting the thread (ModalActivity or the main one), if known. */
    private static void rememberThreadName(final String threadId, final android.app.Activity host) {
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                try {
                    if (!threadId.equals(currentThreadId)) return; // user moved on
                    // The header on screen belongs to the resumed thread fragment; an id reported
                    // by a background sync must not take that chat's name.
                    String open = ps.reso.instaeclipse.utils.ghost.CurrentThreadTracker.currentThreadId();
                    if (open != null && !open.equals(threadId)) return;
                    android.app.Activity a = host != null ? host : UIHookManager.getCurrentActivity();
                    if (a == null) return;
                    View root = a.getWindow() != null ? a.getWindow().getDecorView() : null;
                    if (!(root instanceof ViewGroup)) return;
                    String name = findThreadName(a, (ViewGroup) root);
                    if (name != null) ThreadNames.put(threadId, name);
                } catch (Throwable ignored) {}
            }, 600);
        } catch (Throwable ignored) {}
    }

    /** Resolve the DM thread's display name. Prefer the stable header title view
     *  (com.instagram.android:id/header_title — a Button/TextView holding e.g. "just abdul"), since
     *  the display name can contain spaces the handle regex would reject; fall back to the
     *  handle-token scan only if that view is absent. */
    @SuppressLint("DiscouragedApi")
    private static String findThreadName(android.app.Activity a, ViewGroup root) {
        // Only ever read the DM thread header: a whole-window scan picked up message words
        // ("New", "Finished") and other chats' names.
        int headerId = a.getResources().getIdentifier("direct_thread_header", "id", a.getPackageName());
        View header = headerId != 0 ? root.findViewById(headerId) : null;
        if (!(header instanceof ViewGroup headerGroup)) return null;
        root = headerGroup;
        try {
            int titleId = a.getResources().getIdentifier("header_title", "id", a.getPackageName());
            if (titleId != 0) {
                View t = root.findViewById(titleId);
                if (t instanceof android.widget.TextView tv) {
                    CharSequence cs = tv.getText();
                    if (cs != null) {
                        String s = cs.toString().trim();
                        if (!s.isEmpty()) return s;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return findHandle(root);
    }

    /** Depth-first scan for a handle-like TextView token (@username style: letters/digits/._), the
     *  DM thread header's title. Bounded so it stays cheap on a large view tree. Requires at least
     *  one letter so a stray all-digit token (timestamp, count) is never mistaken for a name. */
    private static String findHandle(ViewGroup vg) {
        java.util.ArrayDeque<View> stack = new java.util.ArrayDeque<>();
        stack.push(vg);
        int visited = 0;
        while (!stack.isEmpty() && visited < 400) {
            View v = stack.pop();
            visited++;
            if (v instanceof android.widget.TextView) {
                CharSequence cs = ((android.widget.TextView) v).getText();
                if (cs != null) {
                    String s = cs.toString().trim();
                    // handle-like AND contains at least one letter (never an all-digit count/time)
                    if (s.matches("[a-zA-Z0-9._]{2,30}") && s.matches(".*[a-zA-Z].*")) return s;
                }
            } else if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) stack.push(g.getChildAt(i));
            }
        }
        return null;
    }

    /** Tells disappearing messages apart: they leave a chat by themselves. Null = not found, then nothing is inferred. */
    private DisappearingMark disappearing;

    /** Lines Instagram writes itself ("named the group", calls, placeholders): they come and go without anybody unsending. */
    static boolean isNotice(org.json.JSONObject message) {
        String type = message == null ? "" : message.optString("item_type", "");
        return type.equals("action_log") || type.equals("video_call_event") || type.endsWith("placeholder");
    }

    private final ReplacedChats chats = new ReplacedChats();

    private String chatOf(Object entry) {
        Owner known = owners.get(entry);
        if (known != null) return known.account + ":" + known.thread;
        String account = ownership.accountOf(entry), thread = account == null ? null : threadIdOfEntry(entry);
        return thread == null ? null : account + ":" + thread;
    }

    private void rememberChat(Object entry) {
        try {
            if (FeatureFlags.keepUnsentMessages && !ownership.messagesOf(entry).isEmpty()) chats.remember(chatOf(entry), entry);
        } catch (Throwable ignored) { }
    }

    /** What the previous object of this chat had and the page that fills the new, still empty one lacks. */
    private List<Object> missingAfterReplacement(Object entry, List<?> page) {
        try {
            if (!ownership.messagesOf(entry).isEmpty()) return Collections.emptyList();
            Object old = chats.before(chatOf(entry), entry);
            return old == null ? Collections.emptyList() : ReplacedChats.missing(ownership.messagesOf(old), page,
                    ownership::identityOf, ownership.order(), System.currentTimeMillis());
        } catch (Throwable ignored) { return Collections.emptyList(); }
    }

    /**
     * Messages of the other person that a fresh page from the server no longer has: unsent while this
     * account was not connected. The remove method is never called for those.
     *
     * @return ids of the messages to put back, empty when nothing is kept in the chat
     */
    private Set<String> keepMissing(Object entry, List<Object> missing) {
        Set<String> keep = new LinkedHashSet<>();
        if (disappearing == null) return keep;
        List<Object> candidates = new java.util.ArrayList<>();
        List<UnsentMessageResolver.Selection> selections = new java.util.ArrayList<>();
        int unconfirmed = 0;
        for (Object message : missing) {
            UnsentMessageResolver.Selection gone = ownership.describe(entry, message);
            if (gone == null || gone.own || gone.serverIdentity() == null || disappearing.test(message) || BulkUnsend.isOwnUnsend(gone.identity())
                    || isNotice(ChatExportHook.toJson(message))) continue;
            boolean told = UnsentEvents.isConfirmed(gone.identity());
            // With the server's events in view, a message that only left the cache is a trim, not an unsend.
            if (UnsentEvents.deltasBound && !told) { unconfirmed++; continue; }
            candidates.add(message);
            selections.add(gone);
        }
        if (unconfirmed > 0)
            ModuleLog.line("(InstaEclipse | KeepUnsent) " + unconfirmed + " missing message(s) without an unsend from the server, not kept");
        if (!UnsentEvents.deltasBound && isReloadNotUnsend(candidates.size())) {
            ModuleLog.line("(InstaEclipse | KeepUnsent) ignored " + candidates.size() + " missing message(s): a reload, not unsends");
            return keep;
        }
        for (int i = 0; i < candidates.size(); i++) {
            Object message = candidates.get(i);
            UnsentMessageResolver.Selection gone = selections.get(i);
            Owner owner = owners.get(entry);
            String thread = owner != null ? owner.thread : threadIdOfEntry(entry);
            if (thread == null || (owner != null && !owner.account.equals(gone.accountId))) continue;
            if (retained.contains(gone.accountId, thread, gone.identity(), gone.senderId)) continue;
            logMessage(message, thread, gone.identity(), gone.accountId, gone.senderId, false);
            ps.reso.instaeclipse.library.android.DirectMirrorCapture.markUnsent(
                    gone.accountId, thread, gone.identity(), gone.senderId);
            // Records belong to the native store that opened this entry (see hookEntryLookup).
            Object store = owner == null ? null : owner.store.get();
            boolean kept = FeatureFlags.keepUnsentInChat && store != null && retained.protect(entry, store,
                    gone.accountId, thread, gone.identity(), gone.senderId, message);
            DirectTrace.event(gone.accountId, thread, gone.identity(), "unsent_missing",
                    "result=received kept=" + kept + " confirmed=" + UnsentEvents.isConfirmed(gone.identity()));
            if (kept) keep.add(gone.identity());
        }
        return keep;
    }

    /** More received messages than this vanishing at once is Instagram reloading the chat, not people unsending. */
    static final int MAX_UNSENT_AT_ONCE = 10;

    static boolean isReloadNotUnsend(int count) { return count > MAX_UNSENT_AT_ONCE; }

    /** The part of {@code before} that is no longer in {@code after}, by identity. */
    static List<Object> missingFrom(List<Object> before, List<Object> after) {
        return missingFrom(before, after, message -> null);
    }

    /** As above, but a new object for a message that is still there (same id) is not missing either. */
    static List<Object> missingFrom(List<Object> before, List<Object> after, java.util.function.Function<Object, String> id) {
        Set<Object> left = Collections.newSetFromMap(new IdentityHashMap<>());
        left.addAll(after);
        Set<String> ids = new java.util.HashSet<>();
        for (Object message : after) {
            String known = message == null ? null : id.apply(message);
            if (known != null) ids.add(known);
        }
        List<Object> missing = new java.util.ArrayList<>();
        for (Object message : before) {
            if (message == null || left.contains(message)) continue;
            String known = id.apply(message);
            if (known == null || !ids.contains(known)) missing.add(message);
        }
        return missing;
    }

    /** The chat an entry belongs to: its DirectThreadKey comes from the entry or from one of its fields. */
    static String threadIdOfEntry(Object entry) {
        try {
            Object key = keyFrom(entry);
            for (Class<?> c = entry.getClass(); key == null && c != null && c != Object.class; c = c.getSuperclass())
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    f.setAccessible(true);
                    if ((key = keyFrom(f.get(entry))) != null) break;
                }
            return CurrentConversation.threadIdOfKey(key);
        } catch (Throwable ignored) { return null; }
    }

    private static Object keyFrom(Object owner) throws Exception {
        if (owner == null) return null;
        for (Class<?> c = owner.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (Method m : c.getDeclaredMethods())
                if (m.getParameterCount() == 0 && !Modifier.isStatic(m.getModifiers()) && m.getReturnType().getName().equals(DTK)) {
                    m.setAccessible(true);
                    return m.invoke(owner);
                }
        return null;
    }

    // ── Removal: log the message's text, then let Instagram remove it ───────────
    private void hookRemovePrimitive(DexKitBridge bridge, ClassLoader classLoader) {
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                onSettingsChanged();
                if (!FeatureFlags.keepUnsentMessages || param.args.length == 0) return;
                String thread = CurrentConversation.threadIdOfKey(param.args[0]);
                String id = param.args.length > 1 && param.args[1] instanceof String value ? value : null;
                String client = param.args.length > 2 && param.args[2] instanceof String value ? value : null;
                if ((id != null && BulkUnsend.isOwnUnsend(id))
                        || (client != null && BulkUnsend.isOwnUnsend(client))) {
                    retained.forgetRemoval(param.thisObject, thread, id, client);
                    DirectTrace.event(null, thread, id, "unsent_remove", "result=bulk_own");
                    return;
                }
                UnsentMessageResolver.Selection selected = ownership == null || param.args.length < 3 ? null
                        : ownership.lookup(param.thisObject, param.args[0], id, client);
                if (userDeletedLocally()) {
                    if (selected != null) retained.forget(selected.threadEntry, selected.identity());
                    else retained.forgetRemoval(param.thisObject, thread, id, client);
                    DirectTrace.event(selected == null ? null : selected.accountId, thread, id,
                            "unsent_remove", "result=local_delete");
                    return;
                }
                if (selected != null && selected.own) {
                    retained.forget(selected.threadEntry, selected.identity());
                    DirectTrace.event(selected.accountId, thread, selected.identity(), "unsent_remove", "result=own");
                    // Our own message is only listed when asked for; it always leaves the chat.
                    if (FeatureCatalog.on("unsent_own") && selected.serverIdentity() != null && thread != null)
                        logMessage(selected.message, thread, selected.serverIdentity(), selected.accountId, selected.senderId, true);
                    return;
                }
                if (selected != null) {
                    if (selected.serverIdentity() != null && thread != null) {
                        logMessage(selected.message, thread, selected.serverIdentity(), selected.accountId, selected.senderId, false);
                    }
                    ps.reso.instaeclipse.library.android.DirectMirrorCapture.markUnsent(
                            selected.accountId, thread, selected.serverIdentity(), selected.senderId);
                    boolean kept = selected.serverIdentity() != null && FeatureFlags.keepUnsentInChat && retentionReady
                            && retained.protect(selected.threadEntry, param.thisObject, selected.accountId,
                            thread, selected.identity(), selected.senderId, selected.message);
                    DirectTrace.event(selected.accountId, thread, selected.identity(), "unsent_remove",
                            "result=received kept=" + kept + " server_id=" + (selected.serverIdentity() != null)
                                    + " confirmed=" + UnsentEvents.isConfirmed(selected.identity()));
                    if (kept) {
                        param.setResult(null);
                        UnsentMarkerHook.refreshVisible(); // the row may already be on screen
                    }
                    return;
                }
                // Do not guess ownership by walking arbitrary fields.
                retained.forgetRemoval(param.thisObject, thread, id, client);
                DirectTrace.event(null, thread, id, "unsent_remove", "result=unresolved");
            }
        };

        if (DexKitCache.isCacheValid()) {
            List<Method> cached = DexKitCache.loadMethods(CACHE_KEY, classLoader);
            if (cached != null && !cached.isEmpty()) {
                for (Method m : cached) XposedBridge.hookMethod(m, hook);
                FeatureStatusTracker.setHooked("KeepUnsentMessages");
                ModuleLog.line("(InstaEclipse | KeepUnsent) ✅ remove hooked (cached) " + cached.size());
                return;
            }
        }

        try {
            LinkedHashSet<Class<?>> stores = new LinkedHashSet<>();
            for (String anchor : STORE_ANCHORS) {
                List<MethodData> users = StringTables.withoutTables(DexKitQueryCache.findMethod(bridge, FindMethod.create()
                        .matcher(MethodMatcher.create().usingStrings(anchor))));
                // 457+: the anchor lives in a shared string table (DirectThreadStoreImpl.H2v loads it by index).
                if (users.isEmpty()) users = StringTables.findUsers(bridge, anchor);
                for (MethodData md : users) {
                    try { stores.add(md.getMethodInstance(classLoader).getDeclaringClass()); } catch (Throwable ignored) {}
                }
                if (!stores.isEmpty()) break;
            }
            java.util.List<Method> hooked = new java.util.ArrayList<>();
            for (Class<?> store : stores) {
                for (Method m : ps.reso.instaeclipse.utils.core.SafeReflect.methods(store)) {
                    if (m.getReturnType() != void.class || !Modifier.isSynchronized(m.getModifiers())) continue;
                    Class<?>[] p = m.getParameterTypes();
                    boolean r3 = p.length == 3 && p[0].getName().equals(DTK) && p[1] == String.class && p[2] == String.class;
                    boolean r4 = p.length == 4 && p[0].getName().equals(DTK) && p[1] == String.class && p[2] == String.class && p[3] == boolean.class;
                    if (!r3 && !r4) continue;
                    try {
                        m.setAccessible(true);
                        XposedBridge.hookMethod(m, hook);
                        hooked.add(m);
                        ModuleLog.line("(InstaEclipse | KeepUnsent) ✅ remove hook → " + store.getName() + "." + m.getName() + " (" + p.length + "-arg)");
                    } catch (Throwable t) { ModuleLog.error("(InstaEclipse | KeepUnsent) ⚠️ " + t.getMessage()); }
                }
                if (!hooked.isEmpty()) break;
            }
            if (hooked.isEmpty()) { ModuleLog.line("(InstaEclipse | KeepUnsent) ❌ remove primitive not found"); if (!retentionReady) FeatureStatusTracker.setMissing("KeepUnsentMessages"); return; }
            DexKitCache.saveMethods(CACHE_KEY, hooked);
            FeatureStatusTracker.setHooked("KeepUnsentMessages");
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | KeepUnsent) ❌ remove: " + t);
        }
    }

    private record Owner(java.lang.ref.WeakReference<Object> store, String account, String thread) {}
    private final java.util.Map<Object, Owner> owners = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static volatile KeepUnsentMessagesHook instance;

    // Only re-arm an object Instagram still has in its own exact conversation.
    // SQLite supplies identity, never a fabricated model or attachment.
    static void recoverVisible(String account, String thread, String item, String sender) {
        KeepUnsentMessagesHook self = instance;
        if (self == null || retained.contains(account, thread, item, sender)) return;
        java.util.List<Object> candidates = new java.util.ArrayList<>();
        synchronized (self.owners) {
            self.owners.forEach((entry, owner) -> {
                if (account.equals(owner.account) && thread.equals(owner.thread)) candidates.add(entry);
            });
        }
        for (Object entry : candidates) {
            Owner owner = self.owners.get(entry);
            if (owner == null || !account.equals(owner.account) || !thread.equals(owner.thread)) continue;
            Object store = owner.store.get();
            if (store == null) continue;
            synchronized (entry) {
                if (self.owners.get(entry) != owner || !FeatureFlags.keepUnsentMessages || !FeatureFlags.keepUnsentInChat) continue;
                Object model = self.ownership.verifiedLive(store, entry, account, item, sender);
                if (model == null) continue;
                if (retained.protect(entry, store, account, thread, item, sender, model)) {
                    DirectTrace.event(account, thread, item, "unsent_rebind", "result=verified_live");
                    return;
                }
            }
        }
    }

    private void hookEntryLookup() {
        instance = this;
        try {
            XposedBridge.hookMethod(ownership.entryLookupMethod(), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable() || !FeatureFlags.keepUnsentMessages || !FeatureFlags.keepUnsentInChat) return;
                    Object entry = param.getResult();
                    String account = ownership.accountOfEntry(param.thisObject, entry);
                    String thread = CurrentConversation.threadIdOfKey(param.args[0]);
                    if (account == null || thread == null || entry == null) return;
                    Owner old = owners.get(entry);
                    if (old == null || old.store.get() != param.thisObject || !account.equals(old.account)
                            || !thread.equals(old.thread)) {
                        owners.put(entry, new Owner(new java.lang.ref.WeakReference<>(param.thisObject), account, thread));
                        UnsentMarkerHook.refreshVisible();
                    }
                    java.util.concurrent.CountDownLatch seeding = seedFromHistory(param.thisObject, entry, account, thread);
                    // Instagram builds the list right after this lookup: give the rebuild a short,
                    // bounded head start so restored rows are in the first list, off the UI thread only.
                    if (seeding != null && android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
                        long started = System.nanoTime();
                        try {
                            boolean done = seeding.await(SEED_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                            DirectTrace.event(account, thread, null, "unsent_seed_wait", "done=" + done
                                    + " ms=" + (System.nanoTime() - started) / 1_000_000L);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    if (retained.size() == 0) return;
                    int moved = retained.rebind(entry, param.thisObject, account, thread);
                    if (moved > 0) DirectTrace.event(account, thread, null, "unsent_entry", "rebound=" + moved);
                    placeNow(entry, account, thread);
                }
            });
        } catch (RuntimeException | LinkageError failure) {
            ModuleLog.line("(InstaEclipse | KeepUnsent) entry lookup observer unavailable");
        }
    }

    /** Reapply the mark only for the same account, thread, item and sender. */
    private void installMarker(DexKitBridge bridge, ClassLoader classLoader) {
        final UnsentMessageResolver resolver = ownership;
        Field modelThread = null;
        try {
            Class<?> base = classLoader.loadClass(IgNames.c("X.01hK"));
            for (Class<?> c = base; c != null && modelThread == null; c = c.getSuperclass()) {
                for (Field field : ps.reso.instaeclipse.utils.core.SafeReflect.fields(c)) {
                    if (field.getName().equals(IgNames.m("0DKm.A0T")) && field.getType().getName().equals(DTK)) {
                        field.setAccessible(true);
                        modelThread = field;
                        break;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Other host builds can still mark the exact native objects retained in this session.
        }
        final Field scopedThread = modelThread;
        UnsentMarkerHook.install(bridge, classLoader, resolver.messageType(), new UnsentMarkerHook.Matcher() {
            private CurrentConversation.Snapshot cachedScope;

            @Override public boolean any() {
                return retained.size() > 0 || ps.reso.instaeclipse.utils.ghost.UnsentLog.hasVerified();
            }

            @Override public boolean retained(View row, Object message) {
                String id = resolver.identityOf(message);
                String sender = resolver.senderOf(message);
                Activity activity = UnsentMarkerHook.rowActivity(row);
                if (id == null || sender == null || activity == null) return false;
                CurrentConversation.Snapshot scope = CurrentConversation.resolveCached(activity, cachedScope);
                cachedScope = scope;
                if (scope == null || scope.accountId.equals(sender)) return false;
                try {
                    String modelScope = scopedThread != null && scopedThread.getDeclaringClass().isInstance(message)
                            ? CurrentConversation.threadIdOfKey(scopedThread.get(message)) : null;
                    if (modelScope != null && !scope.threadId.equals(modelScope)) return false;
                    if (modelScope != null && retained.contains(scope.accountId, scope.threadId, id, sender)) return true;
                    // Rehydrated rows can lack A0T. Require attachment to this activity's
                    // actual message list and a verified four-field database identity.
                    if (modelScope != null || UnsentMarkerHook.inCurrentList(activity, row)) {
                        if (ps.reso.instaeclipse.utils.ghost.UnsentLog.containsVerified(
                                scope.accountId, scope.threadId, id, sender)) {
                            UnsentMarkerHook.recover(scope.accountId, scope.threadId, id, sender);
                            return true;
                        }
                    }
                } catch (IllegalAccessException ignored) {}
                return retained.containsNative(scope.accountId, scope.threadId, id, sender, message);
            }
        });
    }

    public static void historyReady() { UnsentMarkerHook.refreshVisible(); }

    // ── Durable retention ──────────────────────────────────────────────────────
    // Session retention holds Instagram's own objects, which die with the process; Instagram's
    // database already dropped the row, so after a restart or a later refresh the message used to
    // vanish for good. Each verified history row (account, conversation, item, sender) keeps the
    // message JSON Instagram's own serializer wrote. When Instagram opens that conversation's entry,
    // the row is rebuilt with Instagram's own reader, checked against the same identity, and handed
    // to the existing reconcile path, which inserts it in native order on the next list update.

    private static final int RESTORE_LIMIT = 200;
    /** Payloads Instagram's reader rejected in this process: not retried on every list update. */
    private final Set<String> unparsable = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Entry object → history revision it was last seeded for. */
    private final java.util.Map<Object, Long> seeded = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private static final long SEED_WAIT_MS = 250;

    /** Starts the rebuild for a new (entry, history revision); its latch, or null when nothing started. */
    private java.util.concurrent.CountDownLatch seedFromHistory(Object store, Object entry, String account, String thread) {
        if (ownership == null || !retentionReady) return null;
        long revision = ps.reso.instaeclipse.utils.ghost.UnsentLog.revision();
        Long previous = seeded.put(entry, revision);
        if (previous != null && previous == revision) return null;
        java.util.concurrent.CountDownLatch finished = new java.util.concurrent.CountDownLatch(1);
        java.lang.ref.WeakReference<Object> storeRef = new java.lang.ref.WeakReference<>(store);
        java.lang.ref.WeakReference<Object> entryRef = new java.lang.ref.WeakReference<>(entry);
        HISTORY.execute(() -> {
            try {
                restore(storeRef, entryRef, account, thread);
            } catch (RuntimeException | LinkageError failure) {
                Object e = entryRef.get();
                if (e != null) seeded.remove(e);
                DirectTrace.event(account, thread, null, "unsent_restore", "result=" + failure.getClass().getSimpleName());
            } finally {
                finished.countDown();
            }
        });
        return finished;
    }

    private void restore(java.lang.ref.WeakReference<Object> storeRef, java.lang.ref.WeakReference<Object> entryRef,
                         String account, String thread) {
        if (!FeatureFlags.keepUnsentMessages || !FeatureFlags.keepUnsentInChat) return;
        var rows = ps.reso.instaeclipse.utils.ghost.UnsentLog.restorable(account, thread, RESTORE_LIMIT);
        if (rows.isEmpty()) return;
        Object firstStore = storeRef.get(), firstEntry = entryRef.get();
        if (firstStore == null || firstEntry == null) return;
        java.util.Map<String, String> json = new java.util.HashMap<>();
        List<ps.reso.instaeclipse.utils.ghost.UnsentLog.Restorable> missing = new java.util.ArrayList<>();
        for (var row : rows) {
            // Kept only counts on the live entry of the live store: Instagram may have recreated its
            // store, and records of the old one are never reconciled into the open list.
            if (retained.containsOn(firstEntry, firstStore, account, thread, row.item(), row.sender())) continue;
            if (row.json() != null) json.put(row.item(), row.json());
            else missing.add(row);
        }
        int mirrorFound = 0;
        // Rows saved before payloads were kept: the module mirror may still hold the message.
        for (int from = 0; from < missing.size(); from += ps.reso.instaeclipse.library.android.MirrorContract.LATEST_MAX) {
            var chunk = missing.subList(from, Math.min(missing.size(), from + ps.reso.instaeclipse.library.android.MirrorContract.LATEST_MAX));
            List<String> ids = new java.util.ArrayList<>(chunk.size());
            for (var row : chunk) ids.add(row.item());
            List<String> found = ps.reso.instaeclipse.library.android.DirectNativeHistory.latestJson(account, thread, ids);
            if (found == null) { mirrorFound = -1; break; }
            for (int i = 0; i < chunk.size(); i++) {
                String value = found.get(i);
                if (value == null || value.isEmpty()) continue;
                json.put(chunk.get(i).item(), value);
                mirrorFound++;
                ps.reso.instaeclipse.utils.ghost.UnsentLog.attachJson(account, thread, chunk.get(i).item(), chunk.get(i).sender(), value);
            }
        }
        // A disappearing photo/video unsent before the module kept its copy has no media left:
        // rebuilt, it renders an empty tile whose tap opens Instagram's viewer on nothing.
        Set<String> withoutCopy = new java.util.HashSet<>();
        List<String> visual = new java.util.ArrayList<>();
        for (var row : rows)
            if (ps.reso.instaeclipse.library.android.DirectNativeHistory.disappearing(json.get(row.item()))) visual.add(row.item());
        for (int from = 0; from < visual.size(); from += ps.reso.instaeclipse.library.android.MirrorContract.LATEST_MAX) {
            List<String> chunk = visual.subList(from, Math.min(visual.size(), from + ps.reso.instaeclipse.library.android.MirrorContract.LATEST_MAX));
            boolean[] has = ps.reso.instaeclipse.library.android.DirectNativeHistory.keptCopies(account, thread, chunk);
            for (int i = 0; i < chunk.size(); i++) if (has == null || !has[i]) withoutCopy.add(chunk.get(i));
        }
        int seededCount = 0, live = 0, rejected = 0, absent = 0, kept = 0, noCopy = 0, placeholders = 0;
        for (var row : rows) {
            Object store = storeRef.get(), entry = entryRef.get();
            if (store == null || entry == null) return;
            if (retained.containsOn(entry, store, account, thread, row.item(), row.sender())) { kept++; continue; }
            // 1) Instagram still holds the row (cold start reads its local cache before the server
            //    sync drops it): protect that exact object now, and keep its JSON for next time.
            Object current;
            synchronized (entry) {
                Owner owner = owners.get(entry);
                if (owner == null || owner.store.get() != store || !account.equals(owner.account)
                        || !thread.equals(owner.thread) || !FeatureFlags.keepUnsentInChat) return;
                current = ownership.verifiedLive(store, entry, account, row.item(), row.sender());
                if (current != null && retained.protect(entry, store, account, thread, row.item(), row.sender(), current)) {
                    retained.forgetElsewhere(entry, account, thread, row.item());
                    live++;
                }
            }
            if (current != null) {
                if (json.get(row.item()) == null) {
                    var serialized = ps.reso.instaeclipse.library.android.DirectMirrorCapture.historyModel(current, account, thread);
                    if (serialized != null && row.item().equals(serialized.itemId))
                        ps.reso.instaeclipse.utils.ghost.UnsentLog.attachJson(account, thread, row.item(), row.sender(), serialized.json);
                }
                continue;
            }
            // 2) Rebuild it from the stored JSON with Instagram's own reader.
            String payload = json.get(row.item());
            if (payload == null) { absent++; continue; }
            if (withoutCopy.contains(row.item())) {
                // No media left: rebuild it as a text note with the same identity, or not at all.
                payload = ps.reso.instaeclipse.library.core.LostMediaPlaceholder.of(payload, java.util.Locale.getDefault());
                if (payload == null) { noCopy++; continue; }
                placeholders++;
            }
            String attempt = account + "|" + thread + "|" + row.item();
            if (unparsable.contains(attempt)) { rejected++; continue; }
            Object model = ps.reso.instaeclipse.library.android.DirectNativeHistory.parseMessage(
                    ownership.sessionOf(store), payload);
            if (model == null || !row.item().equals(ownership.identityOf(model))
                    || !row.sender().equals(ownership.senderOf(model))) {
                if (unparsable.size() < 4096) unparsable.add(attempt);
                rejected++;
                continue;
            }
            synchronized (entry) {
                Owner owner = owners.get(entry);
                if (owner == null || owner.store.get() != store || !account.equals(owner.account)
                        || !thread.equals(owner.thread) || !FeatureFlags.keepUnsentInChat) return;
                if (retained.containsOn(entry, store, account, thread, row.item(), row.sender())) continue;
                if (retained.protect(entry, store, account, thread, row.item(), row.sender(), model)) {
                    retained.forgetElsewhere(entry, account, thread, row.item());
                    seededCount++;
                }
                else rejected++;
            }
        }
        DirectTrace.event(account, thread, null, "unsent_restore", "rows=" + rows.size() + " kept=" + kept
                + " rebuilt=" + seededCount + " no_copy=" + noCopy + " placeholder=" + placeholders + " live=" + live + " no_payload=" + absent + " rejected=" + rejected
                + " mirror=" + mirrorFound + "/" + missing.size());
        if (seededCount + live > 0) {
            Object entry = entryRef.get();
            placeNow(entry, account, thread);
            UnsentMarkerHook.refreshVisible();
        }
    }

    public static void onHistoryRemoved(String account, String thread, String item) {
        retained.forgetHistory(account == null || account.isEmpty() ? null : account, thread, item);
        UnsentMarkerHook.refreshVisible();
    }

    /** Optional, session-only reconcile protection; refuse ambiguous or unrelated entry classes. */
    private boolean hookReconcile(DexKitBridge bridge, ClassLoader loader) {
        try {
            Set<Method> candidates = new LinkedHashSet<>();
            for (MethodData data : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                    MethodMatcher.create().usingStrings(RECONCILE_ANCHOR)))) {
                Class<?> owner = data.getMethodInstance(loader).getDeclaringClass();
                if (owner != ownership.entryType()) continue;
                for (Method method : ps.reso.instaeclipse.utils.core.SafeReflect.methods(owner)) {
                    Class<?>[] parameters = method.getParameterTypes();
                    if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class
                            || parameters.length != 6 || parameters[0] != owner) continue;
                    boolean lists = true;
                    for (int i = 1; i < parameters.length; i++)
                        if (!List.class.isAssignableFrom(parameters[i])) lists = false;
                    if (lists) candidates.add(method);
                }
            }
            if (candidates.size() != 1) return false;
            Method method = candidates.iterator().next();
            method.setAccessible(true);
            final Class<?> locked = method.getDeclaringClass(); // a static synchronized method locks its class
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                /** The cached part of the chat and the server's page, both as they were before the merge. */
                private final ThreadLocal<List<Object>> cached = new ThreadLocal<>(), fetched = new ThreadLocal<>();
                private final ThreadLocal<List<Object>> replaced = new ThreadLocal<>();

                @Override @SuppressWarnings("unchecked")
                protected void beforeHookedMethod(MethodHookParam param) {
                    cached.remove();
                    fetched.remove();
                    replaced.remove();
                    if (!FeatureFlags.keepUnsentMessages) return;
                    if (param.args.length == 6 && param.args[1] instanceof List && param.args[2] instanceof List<?> page
                            && !page.isEmpty()) {
                        cached.set(new java.util.ArrayList<>((List<Object>) param.args[1]));
                        fetched.set(new java.util.ArrayList<>((List<Object>) page));
                        replaced.set(missingAfterReplacement(param.args[0], page));
                    }
                    if (!FeatureFlags.keepUnsentInChat) return;
                    try { keepThroughMerge(param.args); }
                    catch (Throwable failure) { ModuleLog.line("(InstaEclipse | KeepUnsent) merge guard declined incompatible data"); }
                }

                @Override @SuppressWarnings("unchecked")
                protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                    onSettingsChanged();
                    List<Object> before = cached.get(), page = fetched.get(), gone = replaced.get();
                    cached.remove();
                    fetched.remove();
                    replaced.remove();
                    if (!FeatureFlags.keepUnsentMessages || param.hasThrowable()) return;
                    Object[] args = param.args;
                    if (args == null || args.length != 6 || args[0] == null) return;
                    try {
                        synchronized (args[0]) {
                            Set<String> missing = before == null ? Collections.emptySet() : unsentWhileAway(args, before, page, gone);
                            rememberChat(args[0]);
                            if (!FeatureFlags.keepUnsentInChat) return;
                            List<Object> live = findLiveList(args);
                            if (live == null) {
                                // 459 hands over a part of the chat instead of the stored list itself.
                                if (missing.isEmpty()) return;
                                List<Object> part = (List<Object>) args[1];
                                java.util.List<List<Object>> others = new java.util.ArrayList<>();
                                for (int i = 2; i < args.length; i++)
                                    if (args[i] instanceof List && args[i] != part) others.add((List<Object>) args[i]);
                                // Instagram let go of its own lock on the reconcile; take it again so the sync
                                // thread never reads the chat while a kept message goes back in.
                                synchronized (locked) { retained.reconcile(args[0], part, others, validator(args[0]), missing); }
                                UnsentMarkerHook.refreshVisible();
                                return;
                            }
                            java.util.List<List<Object>> deltas = new java.util.ArrayList<>();
                            for (int i = 1; i < args.length; i++)
                                if (args[i] instanceof List && args[i] != live) deltas.add((List<Object>) args[i]);
                            List<UnsentRetentionState.Record> held = retained.snapshot(args[0]);
                            // X.01pO.A0D(entry, live, incoming, added, updated, removed): the third list is
                            // what Instagram hands the screen as new rows (X.07xo first list).
                            List<Object> announced = args[3] instanceof List && args[3] != live ? (List<Object>) args[3] : null;
                            int announcedBefore = announced == null ? -1 : announced.size();
                            learnLiveField(args[0], live);
                            int restored = retained.reconcile(args[0], live, deltas, announced, validator(args[0]));
                            if (!held.isEmpty()) {
                                UnsentRetentionState.Record first = held.get(0);
                                DirectTrace.event(first.accountId, first.threadId, null, "unsent_reconcile",
                                        "protected=" + held.size() + " restored=" + restored
                                                + " announced=" + (announced == null ? "none" : String.valueOf(announced.size() - announcedBefore))
                                                + " live=" + live.size() + " incoming=" + (args[2] instanceof List<?> in ? in.size() : -1)
                                                + " remaining=" + retained.snapshot(args[0]).size());
                            }
                            if (!missing.isEmpty()) UnsentMarkerHook.refreshVisible();
                        }
                    } catch (Throwable failure) {
                        ModuleLog.line("(InstaEclipse | KeepUnsent) optional reconcile declined incompatible data");
                    }
                }
            });
            // Chats loaded from Instagram's own storage
            for (java.lang.reflect.Constructor<?> created : ownership.entryType().getDeclaredConstructors())
                XposedBridge.hookMethod(created, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (!param.hasThrowable()) rememberChat(param.thisObject);
                    }
                });
            return true;
        } catch (Throwable failure) {
            ModuleLog.error("(InstaEclipse | KeepUnsent) optional reconcile binding unavailable");
            return false;
        }
    }

    /** What this merge took out of the chat although the server's page covers it. Caller holds the entry lock. */
    @SuppressWarnings("unchecked")
    private Set<String> unsentWhileAway(Object[] args, List<Object> before, List<Object> page, List<Object> replaced) {
        List<Object> dropped = missingFrom(before, (List<Object>) args[1], ownership::identityOf);
        // Only what the server's page covers: the rest was trimmed from the cache, not unsent.
        List<Object> left = ReplacedChats.withinPage(dropped, page, ownership::identityOf, ownership.order(),
                System.currentTimeMillis());
        if (replaced != null) left.addAll(replaced);
        return left.isEmpty() ? Collections.emptySet() : keepMissing(args[0], left);
    }

    /**
     * X.01pO.A0D(entry, cached, incoming, added, removed, updated) drops every cached row the
     * server page does not carry: retained rows went out as "removed" and the open screen took them
     * off (re-adding them afterwards was not shown). Before the merge, each retained row that is in
     * the cached list is also put into the incoming page at its native position, so the merge sees
     * it as unchanged (same object: equals) and announces nothing. When the cached list is only a
     * slice (load-more), a row is added only strictly inside the page so its cursors do not move.
     */
    @SuppressWarnings("unchecked")
    private void keepThroughMerge(Object[] args) {
        if (args == null || args.length != 6 || args[0] == null) return;
        if (!(args[1] instanceof List<?> cachedRaw) || !(args[2] instanceof List<?> incomingRaw) || args[1] == args[2]) return;
        Object entry = args[0];
        List<UnsentRetentionState.Record> records = retained.snapshot(entry);
        if (records.isEmpty()) return;
        List<Object> cached = (List<Object>) cachedRaw;
        List<Object> incoming = (List<Object>) incomingRaw;
        Field field = liveField;
        boolean whole = false;
        try { whole = field != null && field.getDeclaringClass().isInstance(entry) && field.get(entry) == cached; }
        catch (Throwable ignored) { }
        Set<Object> present = Collections.newSetFromMap(new IdentityHashMap<>());
        present.addAll(cached);
        Set<Object> already = Collections.newSetFromMap(new IdentityHashMap<>());
        already.addAll(incoming);
        int kept = 0;
        synchronized (entry) {
            for (UnsentRetentionState.Record record : records) {
                Object message = record.message;
                if (message == null || !present.contains(message) || already.contains(message)) continue;
                int index = ownership.insertionIndex(incoming, message);
                if (index < 0 || (!whole && (index == 0 || index >= incoming.size()))) continue;
                try { incoming.add(index, message); }
                catch (UnsupportedOperationException readOnly) { return; }
                already.add(message);
                kept++;
            }
        }
        if (kept > 0) {
            UnsentRetentionState.Record first = records.get(0);
            DirectTrace.event(first.accountId, first.threadId, null, "unsent_merge_keep",
                    "kept=" + kept + " whole=" + whole + " incoming=" + incoming.size());
        }
    }

    private UnsentRetentionState.Validator validator(Object entry) {
        return new UnsentRetentionState.Validator() {
            public String identity(Object message) { return ownership.identityOf(message); }
            public int insertionIndex(UnsentRetentionState.Record record, List<Object> messages) {
                return ownership.insertionIndex(messages, record.message);
            }
            public boolean received(UnsentRetentionState.Record record, Object candidate) {
                return ownership.stillReceived(record.store, entry, candidate,
                        record.accountId, record.messageId, record.senderId);
            }
        };
    }

    /** The entry field that holds the loaded message list (X.01pO.A0B), learned from reconcile. */
    private static volatile Field liveField;

    private static void learnLiveField(Object entry, List<Object> live) throws IllegalAccessException {
        if (liveField != null && liveField.getDeclaringClass().isInstance(entry)) return;
        for (Class<?> type = entry.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : ps.reso.instaeclipse.utils.core.SafeReflect.fields(type)) {
                if (Modifier.isStatic(field.getModifiers()) || !List.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                if (field.get(entry) == live) { liveField = field; return; }
            }
        }
    }

    /**
     * Before any reconcile ran (cold start): Instagram 454 keeps the loaded messages in the entry's
     * {@code A0B} list (X.01pO.A0D is always called with it). Only on the verified entry type, and
     * only a list whose elements are all messages.
     */
    private Field liveFieldByShape(Object entry) {
        if (ownership == null || ownership.entryType() == null || !ownership.entryType().isInstance(entry)) return null;
        try {
            for (Field field : ps.reso.instaeclipse.utils.core.SafeReflect.fields(entry.getClass())) {
                if (!field.getName().equals(IgNames.m("01pO.A0B")) || Modifier.isStatic(field.getModifiers())
                        || !List.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                if (!(field.get(entry) instanceof List<?> list)) return null;
                for (Object element : new java.util.ArrayList<>(list)) if (ownership.identityOf(element) == null) return null;
                return field;
            }
        } catch (Throwable unavailable) { return null; }
        return null;
    }

    /**
     * Puts retained rows into the entry's loaded list right away (under the entry's lock), so the
     * screen's first list already holds them. Waiting for Instagram's next server update was too
     * late: the screen builds its list from the cached entry first, and rows that only arrive
     * later as "added" are not placed into the history (they showed only after a reopen).
     */
    private void placeNow(Object entry, String account, String thread) {
        if (entry == null) return;
        Field field = liveField;
        if (field == null || !field.getDeclaringClass().isInstance(entry)) field = liveFieldByShape(entry);
        if (field == null) return;
        if (retained.snapshot(entry).isEmpty()) return;
        try {
            synchronized (entry) {
                Owner owner = owners.get(entry);
                if (owner == null || !account.equals(owner.account) || !thread.equals(owner.thread)) return;
                if (!(field.get(entry) instanceof List<?> loaded)) return;
                @SuppressWarnings("unchecked") List<Object> live = (List<Object>) loaded;
                int placed = retained.reconcile(entry, live, Collections.emptyList(), null, validator(entry));
                if (placed > 0) DirectTrace.event(account, thread, null, "unsent_place", "placed=" + placed + " live=" + live.size());
            }
        } catch (Throwable declined) {
            ModuleLog.line("(InstaEclipse | KeepUnsent) immediate placement declined");
        }
    }

    /** The live list must be the unique list argument also owned by this native thread entry. */
    @SuppressWarnings("unchecked")
    static List<Object> findLiveList(Object[] args) throws IllegalAccessException {
        if (args == null || args.length < 2 || args[0] == null) return null;
        Set<Object> fields = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Class<?> type = args[0].getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : ps.reso.instaeclipse.utils.core.SafeReflect.fields(type)) {
                if (Modifier.isStatic(field.getModifiers()) || !List.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                Object value = field.get(args[0]);
                if (value != null) fields.add(value);
            }
        }
        Set<Object> matches = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 1; i < args.length; i++) if (args[i] instanceof List && fields.contains(args[i])) matches.add(args[i]);
        return matches.size() == 1 ? (List<Object>) matches.iterator().next() : null;
    }

    // ── Thread entry lookup ──────────────────────────────────────────────────────
    /** The per-thread entry class (01eV on 452), which holds the thread's loaded messages. */
    private static Class<?> entryClass;

    /** The entry class declares the reconcile anchored by RECONCILE_ANCHOR. */
    private static void resolveEntryClass(DexKitBridge bridge, ClassLoader classLoader) {
        try {
            for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create()
                    .matcher(MethodMatcher.create().usingStrings(RECONCILE_ANCHOR)))) {
                entryClass = md.getMethodInstance(classLoader).getDeclaringClass();
                ModuleLog.line("(InstaEclipse | KeepUnsent) ✅ thread entry → " + entryClass.getName());
                return;
            }
            ModuleLog.line("(InstaEclipse | KeepUnsent) ❌ thread entry not found");
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | KeepUnsent) ❌ thread entry: " + t);
        }
    }

    private static final java.util.concurrent.Executor HISTORY =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    /** @param own unsent by this account itself: listed only, never kept in the chat or announced */
    private static void logMessage(Object model, String thread, String item, String account, String sender, boolean own) {
        if (account == null || sender == null || sender.isEmpty() || account.equals(sender) != own) return;
        long event = System.currentTimeMillis();
        // Freeze the typed projection before the host mutates the removed model.
        var message = ps.reso.instaeclipse.library.android.DirectMirrorCapture.historyModel(model, account, thread);
        if (message == null) {
            // The identity was verified by Instagram's own lookup; keep the row (and its tag)
            // even when the content cannot be serialized, described as unavailable.
            ModuleLog.line("(InstaEclipse | UnsentLog) serialize_failed");
            if (own) return;
            HISTORY.execute(() -> {
                var result = ps.reso.instaeclipse.utils.ghost.UnsentLog.recordIdentity(account, thread, item, sender, event);
                ModuleLog.line("(InstaEclipse | UnsentLog) identity_only " + result.name());
                saved(result, thread, ps.reso.instaeclipse.utils.ghost.HistoryBody.describe(
                        ps.reso.instaeclipse.utils.ghost.HistoryBody.UNAVAILABLE, null), false);
            });
            return;
        }
        if (!item.equals(message.itemId) || !sender.equals(message.senderId)) {
            ModuleLog.line("(InstaEclipse | UnsentLog) invalid_scope");
            return;
        }
        HISTORY.execute(() -> {
            org.json.JSONObject json = null;
            try { json = new org.json.JSONObject(message.json); } catch (org.json.JSONException unreadable) { /* kept as is */ }
            if (json != null && !UnsentMedia.keeps(UnsentMedia.kind(json))) return; // this kind is switched off
            var result = ps.reso.instaeclipse.utils.ghost.UnsentLog.record(message, event, own);
            ModuleLog.line("(InstaEclipse | UnsentLog) " + result.name());
            if (json != null && result == ps.reso.instaeclipse.utils.ghost.UnsentLog.Outcome.inserted) saveMedia(json, item);
            saved(result, thread, ps.reso.instaeclipse.utils.ghost.HistoryBody.describe(message.itemType, message.text), own);
        });
    }

    private static void saved(ps.reso.instaeclipse.utils.ghost.UnsentLog.Outcome result, String thread, String body, boolean own) {
        switch (result) {
            case inserted -> {
                if (!own) UnsentNotifier.unsent(thread, ThreadNames.resolve(thread), body);
                UnsentMarkerHook.refreshVisible();
            }
            case already_present -> UnsentMarkerHook.refreshVisible();
            default -> { }
        }
    }

    /** Photos, videos, voice messages and GIFs; view-once media is not touched. */
    private static void saveMedia(org.json.JSONObject json, String messageId) {
        String type = json.optString("item_type", "");
        if (!FeatureCatalog.on("unsent_media")
                || !type.equals("media") && !type.equals("voice_media") && !type.equals("animated_media")) return;
        try {
            String[] media = ChatExportHook.mediaForMessage(json, type);
            if (media != null) UnsentMedia.save(messageId, media[0], media[2]);
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | KeepUnsent) media address not read");
        }
    }

}
