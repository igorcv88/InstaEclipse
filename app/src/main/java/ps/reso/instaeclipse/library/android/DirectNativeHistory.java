package ps.reso.instaeclipse.library.android;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.library.core.ImportRequest;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Local-first older pages inside Instagram's own conversation (experimental, off by default).
 *
 * <p>Evidence, Instagram 454.0.0.0.55 (classes5/7/18 bytecode and JADX):</p>
 * <ul>
 *   <li>{@code X.08IJ} is the GraphQL thread page operation (query
 *       IGDirectGetThreadAndPaginatedMessageListQuery). {@code A0G} marks a pagination (older) fetch,
 *       {@code A0A}/{@code A09} its cursor (prev_cursor_item_id), {@code A02} the UserSession,
 *       {@code Dpk()} the thread id.</li>
 *   <li>Its success handlers build {@code X.0Ir8(.., X.0R7T page, ..)} and all end in
 *       {@code A00(0Ir8)} → {@code X.04rC.A06}; {@code A03(0Ir8)} accepts a ready response.</li>
 *   <li>{@code A04(Throwable)} is the failure: with no connectivity ({@code X.04ea.A0D}) it reports
 *       "GQL Temporary failure, will not retry" and the older page never comes.</li>
 *   <li>{@code X.0R7T(01hK, 0ah9, 0ISr, start_cursor, end_cursor, prev_cursor, List messages,
 *       has_previous_page, has_next_page)}: field hashes matched against the GraphQL names.</li>
 *   <li>{@code X.01hN} is the symmetric JsonHelper of the message model {@code X.01hK}: its
 *       {@code A00(generator, msg)} is the serializer the mirror stores, and
 *       {@code parseFromJsonParser} reads it back; {@code X.02dt.A00(String)} makes the parser.</li>
 * </ul>
 *
 * <p>Only a failed older-page fetch is answered, only from messages stored for that exact
 * account and thread, starting strictly before the boundary message Instagram holds. Nothing is
 * written to Instagram's database by this class and no request is sent: Instagram merges the
 * page as if the server had answered. When the mirror has nothing, Instagram's own failure runs.</p>
 */
public final class DirectNativeHistory {
    private static final int PAGE = 20;
    private static final ThreadLocal<Boolean> ANSWERING = new ThreadLocal<>();
    private static final ThreadPoolExecutor LOOKUPS = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> new Thread(task, "ie-native-history"));

    private static volatile Context context;
    private static Field pagination, cursorA, cursorB, opSession, sessionUser, opHandler;
    private static Method opThread, answer, makeParser, currentToken, nextToken, parse;
    /** {@code X.05jn.A01(UserSession, String)}: the session-aware reader the message parser casts to. */
    private static Method sessionParser;
    /**
     * {@code X.01hK.A04(X.05jn)}: Instagram's own parse + {@code A0Q(session)} post-processing, which
     * fills the typed content (voice, media, share...) the row renderers cast. The bare
     * {@code parseFromJsonParser} leaves it null: a rebuilt voice message crashed {@code X.0BXf}.
     */
    private static Method finishedMessage;
    private static Object parser;
    private static Constructor<?> pageCtor, responseCtor;

    private DirectNativeHistory() {}

    /** True while this class hands Instagram a local page (the page observer must not re-offer it). */
    static boolean answering() { return Boolean.TRUE.equals(ANSWERING.get()); }

    static void install(Context app, ClassLoader loader) {
        context = app;
        try {
            Class<?> op = Class.forName("X.08IJ", false, loader);
            Class<?> response = Class.forName("X.0Ir8", false, loader);
            Class<?> page = Class.forName("X.0R7T", false, loader);
            Class<?> message = Class.forName("X.01hK", false, loader);
            Class<?> helper = Class.forName("X.01hN", false, loader);
            Class<?> factory = Class.forName("X.02dt", false, loader);
            pagination = field(op, "A0G", boolean.class);
            cursorA = field(op, "A0A", String.class);
            cursorB = field(op, "A09", String.class);
            opSession = field(op, "A02", Class.forName("com.instagram.common.session.UserSession", false, loader));
            sessionUser = field(opSession.getType(), "userId", String.class);
            opHandler = field(op, "A01", Handler.class);
            opThread = op.getMethod("Dpk");
            answer = op.getMethod("A03", response);
            Method failure = op.getMethod("A04", Throwable.class);
            makeParser = factory.getMethod("A00", String.class);
            Class<?> jsonParser = makeParser.getReturnType();
            currentToken = jsonParser.getMethod("A1b");
            nextToken = jsonParser.getMethod("A1L");
            Field instance = helper.getField("A00");
            parser = instance.get(null);
            parse = helper.getMethod("parseFromJsonParser", jsonParser);
            try {
                Class<?> aware = Class.forName("X.05jn", false, loader);
                Method made = aware.getMethod("A01", opSession.getType(), String.class);
                if (Modifier.isStatic(made.getModifiers()) && aware.isAssignableFrom(made.getReturnType())) sessionParser = made;
                // Matched by shape, not a name lookup (Android Lint crashes on obfuscated literals).
                for (Method finished : message.getDeclaredMethods()) {
                    Class<?>[] in = finished.getParameterTypes();
                    if (!finished.getName().equals("A04") || !Modifier.isStatic(finished.getModifiers())
                            || finished.getReturnType() != message || in.length != 1 || in[0] != aware) continue;
                    finished.setAccessible(true);
                    finishedMessage = finished;
                }
            } catch (ReflectiveOperationException | LinkageError absent) {
                ModuleLog.error("(InstaEclipse | Mirror) session-aware reader unavailable: " + DirectTrace.reason(absent));
            }
            for (Constructor<?> c : page.getConstructors()) {
                Class<?>[] t = c.getParameterTypes();
                if (t.length == 9 && t[0] == message && t[3] == String.class && t[4] == String.class
                        && t[5] == String.class && t[6] == List.class && t[7] == boolean.class && t[8] == boolean.class) {
                    pageCtor = c;
                }
            }
            for (Constructor<?> c : response.getConstructors()) {
                Class<?>[] t = c.getParameterTypes();
                if (t.length == 16 && t[2] == page) responseCtor = c;
            }
            if (pageCtor == null || responseCtor == null) throw new NoSuchMethodException("page/response constructor");
            XposedBridge.hookMethod(failure, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    JitGuard.tick(call.method);
                    if (!FeatureFlags.directMirrorNativeHistory || !FeatureFlags.directMessageMirror) return;
                    try {
                        if (intercept(call)) call.setResult(null);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
                        DirectTrace.summary("native_history", "result=" + mismatch.getClass().getSimpleName());
                    }
                }
            });
            ModuleLog.line("(InstaEclipse | Mirror) native history: older-page failure handler installed (X.08IJ.A04)");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            ModuleLog.error("(InstaEclipse | Mirror) native history unavailable: " + DirectTrace.reason(mismatch));
        }
    }

    /** True when the failure is taken over (answered locally later, or handed back to Instagram). */
    private static boolean intercept(XC_MethodHook.MethodHookParam call) throws ReflectiveOperationException {
        Object op = call.thisObject;
        if (!pagination.getBoolean(op)) {
            DirectTrace.summary("native_history", "stage=skipped reason=not_older_page");
            return false;
        }
        String thread = (String) opThread.invoke(op);
        Object session = opSession.get(op);
        String account = session == null ? null : (String) sessionUser.get(session);
        String cursor = (String) cursorA.get(op);
        if (cursor == null) cursor = (String) cursorB.get(op);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread) || !ImportRequest.validKey(cursor)) {
            DirectTrace.summary("native_history", "stage=skipped reason=unscoped");
            return false;
        }
        Looper looper = Looper.myLooper();
        Handler back = looper != null ? new Handler(looper) : (Handler) opHandler.get(op);
        if (back == null) {
            DirectTrace.summary("native_history", "stage=skipped reason=no_handler");
            return false;
        }
        Object[] args = call.args.clone();
        Method method = (Method) call.method;
        String boundary = cursor;
        try {
            LOOKUPS.execute(() -> {
                Bundle reply = lookup(account, thread, boundary);
                back.post(() -> deliver(op, method, args, account, thread, reply));
            });
        } catch (RejectedExecutionException busy) {
            DirectTrace.summary("native_history", "stage=skipped reason=busy");
            return false;
        }
        DirectTrace.event(account, thread, boundary, "native_history", "stage=lookup");
        return true;
    }

    private static Bundle lookup(String account, String thread, String boundary) {
        Bundle extras = new Bundle();
        extras.putString(ConversationGalleryProvider.ACCOUNT, account);
        extras.putString(ConversationGalleryProvider.THREAD, thread);
        extras.putString(MirrorContract.ITEM, boundary);
        extras.putInt(MirrorContract.LIMIT, PAGE);
        try {
            return context.getContentResolver().call(ConversationGalleryProvider.URI,
                    MirrorContract.PAGE_METHOD, null, extras);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static void deliver(Object op, Method failure, Object[] args, String account, String thread, Bundle reply) {
        ArrayList<String> items = reply == null ? null : reply.getStringArrayList(MirrorContract.ITEMS);
        String reason = reply == null ? "module_unavailable"
                : !reply.getBoolean(MirrorContract.BOUNDARY_KNOWN) ? "boundary_not_stored"
                : items == null || items.isEmpty() ? "nothing_older_stored" : null;
        if (reason == null) {
            try {
                List<Object> messages = new ArrayList<>(items.size());
                for (String json : items) {
                    Object m = message(opSession.get(op), json);
                    if (m != null) messages.add(m);
                }
                if (messages.isEmpty()) {
                    reason = "parse_failed";
                } else {
                    String oldest = oldestId(items);
                    // has_previous_page stays true: the next request is answered from the mirror
                    // again (offline), or by the server once the connection is back.
                    Object page = pageCtor.newInstance(null, null, null, oldest, null, oldest, messages, true, false);
                    Object response = responseCtor.newInstance(null, null, page, null, null, null, null, null,
                            null, null, null, null, null, null, null, null);
                    ANSWERING.set(Boolean.TRUE);
                    try {
                        answer.invoke(op, response);
                    } finally {
                        ANSWERING.remove();
                    }
                    DirectTrace.event(account, thread, oldest, "native_history", "stage=answered items="
                            + messages.size() + " of=" + items.size() + " more=" + reply.getBoolean(MirrorContract.MORE));
                    return;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure2) {
                reason = "answer_" + failure2.getClass().getSimpleName();
            }
        }
        DirectTrace.summary("native_history", "stage=declined reason=" + reason);
        try {
            XposedBridge.invokeOriginalMethod(failure, op, args); // Instagram's own failure path
        } catch (Throwable original) { // whatever Instagram's own method throws
            DirectTrace.summary("native_history", "stage=original_failed error=" + original.getClass().getSimpleName());
        }
    }

    /**
     * Instagram's message model for a JSON its own serializer wrote, or null when the reader is
     * unavailable or rejects it. Callers must still verify identity and sender on the result.
     */
    public static Object parseMessage(Object session, String json) {
        if (json == null || json.isEmpty() || parse == null || makeParser == null) return null;
        try {
            return message(session, json);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError rejected) {
            Throwable cause = rejected.getCause() != null ? rejected.getCause() : rejected;
            DirectTrace.summary("unsent_restore", "result=parse_" + cause.getClass().getSimpleName());
            return null;
        }
    }

    /** Newest mirror JSON per item (positional, "" when absent); null when the mirror cannot answer. Worker thread. */
    public static List<String> latestJson(String account, String thread, List<String> items) {
        Context app = context;
        if (app == null || items == null || items.isEmpty() || items.size() > MirrorContract.LATEST_MAX) return null;
        Bundle extras = new Bundle();
        extras.putString(ConversationGalleryProvider.ACCOUNT, account);
        extras.putString(ConversationGalleryProvider.THREAD, thread);
        extras.putStringArrayList(MirrorContract.ITEMS, new ArrayList<>(items));
        try {
            Bundle reply = app.getContentResolver().call(ConversationGalleryProvider.URI,
                    MirrorContract.LATEST_METHOD, null, extras);
            ArrayList<String> out = reply == null ? null : reply.getStringArrayList(MirrorContract.ITEMS);
            return out != null && out.size() == items.size() ? out : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Positional: which received items have a kept copy; null when the module cannot answer. */
    public static boolean[] keptCopies(String account, String thread, List<String> items) {
        Context app = context;
        if (app == null || items == null || items.isEmpty() || items.size() > MirrorContract.LATEST_MAX) return null;
        Bundle extras = new Bundle();
        extras.putString(ConversationGalleryProvider.ACCOUNT, account);
        extras.putString(ConversationGalleryProvider.THREAD, thread);
        extras.putStringArrayList(MirrorContract.ITEMS, new ArrayList<>(items));
        try {
            Bundle reply = app.getContentResolver().call(ConversationGalleryProvider.URI,
                    ConversationGalleryProvider.HAS_COPY_METHOD, null, extras);
            boolean[] out = reply == null ? null : reply.getBooleanArray(MirrorContract.ITEMS);
            return out != null && out.length == items.size() ? out : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Disappearing media (view once / replay) in Instagram's stored JSON. */
    public static boolean disappearing(String json) {
        if (json == null) return false;
        try {
            String type = new org.json.JSONObject(json).optString("item_type", "");
            return "raven_media".equals(type) || "visual_media".equals(type);
        } catch (org.json.JSONException damaged) {
            return false;
        }
    }

    /** The stored JSON back into Instagram's message model, with Instagram's own reader. */
    private static Object message(Object session, String json) throws ReflectiveOperationException {
        // X.01hN.unsafeParseFromJson casts its reader to the session-aware X.05jn: the plain reader
        // from X.02dt failed every time (ClassCastException inside the invocation).
        // Without the session reader and Instagram's post-processing a message is never rebuilt:
        // an unfinished model renders without its content and crashes the row binders.
        if (sessionParser == null || finishedMessage == null || session == null) return null;
        Object p = sessionParser.invoke(null, session, json);
        if (currentToken.invoke(p) == null) nextToken.invoke(p);
        return finishedMessage.invoke(null, p);
    }

    private static String oldestId(List<String> newestFirst) {
        String last = newestFirst.get(newestFirst.size() - 1);
        try {
            return new org.json.JSONObject(last).optString("item_id", null);
        } catch (org.json.JSONException damaged) {
            return null;
        }
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field f = owner.getDeclaredField(name);
        if (f.getType() != type || Modifier.isStatic(f.getModifiers())) throw new NoSuchFieldException(name);
        f.setAccessible(true);
        return f;
    }
}
