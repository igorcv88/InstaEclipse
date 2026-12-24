package ps.reso.instaeclipse.ui.seekbar;

/** Test access to the package-private scene program builders. */
public final class SceneShadersAccess {
    private SceneShadersAccess() {}

    public static String ring(int style) { return SceneShaders.ring(style); }

    public static String ringSmall(int style) { return SceneShaders.ringSmall(style); }

    public static String chat(int style) { return SceneShaders.chat(style); }
}
