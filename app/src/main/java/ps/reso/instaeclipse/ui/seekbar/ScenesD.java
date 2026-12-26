package ps.reso.instaeclipse.ui.seekbar;

import androidx.annotation.Nullable;

/** Character rings and chat scenes, see {@link SceneShaders}. */
final class ScenesD {

    private ScenesD() {}

    @Nullable
    static String ring(int style) {
        switch (style) {
            case 21: return JordanScene.RING;
            case 22: return PalestineScene.RING;
            case 23: return FranceScene.RING;
            case 24: return UkScene.RING;
            case 25: return EnglandScene.RING;
            case 26: return RussiaScene.RING;
            case 27: return IndiaScene.RING;
            default: return null;
        }
    }

    @Nullable
    static String chat(int style) {
        switch (style) {
            case 21: return JordanScene.CHAT;
            case 22: return PalestineScene.CHAT;
            case 23: return FranceScene.CHAT;
            case 24: return UkScene.CHAT;
            case 25: return EnglandScene.CHAT;
            case 26: return RussiaScene.CHAT;
            case 27: return IndiaScene.CHAT;
            default: return null;
        }
    }













}
