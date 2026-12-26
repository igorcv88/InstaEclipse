package ps.reso.instaeclipse.utils.core;

import android.content.Context;
import android.content.pm.PackageInfo;

import java.util.HashMap;
import java.util.Map;

/**
 * Names inside Instagram that change with every build. The code is written with the names of
 * 454.0.0.0.55; for another known build they are translated here. Found by lining up the bytecode of
 * both builds; every entry was checked to exist with the expected type in both.
 *
 * <p>On a build that isn't listed {@link #known} is false: a 454 name can exist there and mean
 * something else, so nothing that depends on these names may run.</p>
 */
public final class IgNames {
    private static final long V454 = 386005100L, V460 = 386612072L;

    private static volatile Map<String, String> table;

    private IgNames() {}

    /** Call once, before any hook: picks the names for the installed Instagram. */
    public static void init(Context context) {
        try {
            PackageInfo host = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            select(host.versionName, host.getLongVersionCode());
        } catch (Exception unavailable) {
            table = null;
        }
    }

    public static void select(String versionName, long versionCode) {
        table = "454.0.0.0.55".equals(versionName) && Math.abs(versionCode - V454) <= 64 ? new HashMap<>()
                : "460.0.0.30.74".equals(versionName) && Math.abs(versionCode - V460) <= 64 ? names460() : null;
    }

    /** True when the names of the running Instagram are known. */
    public static boolean known() { return table != null; }

    /** The class that is {@code name} ("X.01hK") on 454. */
    public static String c(String name) {
        Map<String, String> t = table;
        if (t == null) return "ie.unknown." + name;          // never a class that means something else
        return t.getOrDefault(name, name);
    }

    /** The member that is {@code key} on 454: "01hK.A0V" for a field, "01hK.A0J()" for a method. */
    public static String m(String key) {
        Map<String, String> t = table;
        String own = key.substring(key.indexOf('.') + 1);
        String name = own.endsWith("()") ? own.substring(0, own.length() - 2) : own;
        if (t == null) return "ie_unknown_" + name;
        return t.getOrDefault(key, name);
    }

    static Map<String, String> names460() {
        Map<String, String> t = new HashMap<>();
        String classes = "00OP 02Cz 017Y 02DC 019w 02GI 01CY 0BhL 01Fo 02LB 01hK 02Kl 01hN 02Kx 01iJ 02Lb 02Qx 04HM"
                + " 02bf 02cw 02jG 01ZY 02vL 0El7 03QJ 05WM 04rC 08Sd 05jn 08ph 09WC 0Kwn 0AG9 0G8L 0AHX 0OBi 0B6n 01U4"
                + " 0B79 0C5V 0BID 0W73 0BMD 0ToL 0BO7 0W88 0BYS 0Dtq 0Bu5 01ST 0CXS 0Hd0 0Ccr 0GEI 0D7T 0Eo6 0D8e 0Eo7"
                + " 0DKm 08Rm 0Ir8 08w3 0KWO 0E1y 0OHZ 0ATQ 0QtM 0GAq 0R7T 08pQ 0ThE 0ElA 0ThI 0Ejf 0Ths 0OBj 0TiJ 0OBx"
                + " 0Trv 0S3T 0YmP 0Ot7 0Yza 0KqT 0Zb2 0rkr 0ZeL 0KxA 0bdF 0S5n 0mbl 0fol 0qeA 06KX 0A5u 01cN";
        String[] c = classes.split(" ");
        for (int i = 0; i < c.length; i += 2) t.put("X." + c[i], "X." + c[i + 1]);
        String members = "019w.A0T A0V 01CY.A02() A00 01Fo.A0K A0J 01Fo.A0x A0z 01Fo.A0y A10 01hK.A0J() A0K 01hN.A00() A01"
                + " 01pO.A0B A0A 02Qx.Dpk() DiZ 04rC.A06() A07 04rC.A08 A06 09WC.Ccj() CN3 0B79.BrO() BXh 0B79.Brl() BYA"
                + " 0B79.CpM() CbV 0BID.A0R() A0k 0CXS.A04 A03 0D7T.A02 A01 0D7T.A0H() A0K 0D8e.A0I() A0L 0DKm.A0T A0U"
                + " 0DKm.A0V A0W 0QtM.A08() A07 0TiJ.A08 A07 0Trv.A07() A08 0Trv.A0y() A11 0Yza.BrX() BXt 0Zb2.DLm() DAp"
                + " 05jn.A1b() A1Q 05jn.A1L() A0x row.AWs() AOk row.Hjg() I1k 0A5u.A01() Ece 04rC.A0E() A0F acv.A0D() A0F";
        String[] m = members.split(" ");
        for (int i = 0; i < m.length; i += 2) t.put(m[i], m[i + 1]);
        return t;
    }
}
