package ps.reso.instaeclipse.utils.core;

/** Kotlin's {@code Unit}, for hooks that skip a function returning it. */
public final class KotlinUnit {

    private KotlinUnit() {}

    /**
     * Unit.INSTANCE, or null where Instagram ships it under an obfuscated name (454: X.06t2). Never
     * throws: only for functions whose result the caller drops, where null does the same job.
     */
    public static Object orNull(ClassLoader cl) {
        try {
            return Class.forName("kotlin.Unit", false, cl).getField("INSTANCE").get(null);
        } catch (ReflectiveOperationException | LinkageError renamed) {
            return null;
        }
    }
}
