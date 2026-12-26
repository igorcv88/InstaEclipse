package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.RenderNode;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.HashMap;
import java.util.Map;

/** Finding a Compose message bubble's corners and its place in the row. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlassComposeRowsTest {
    private static float[] read(Path p) {
        RectF b = new RectF();
        p.computeBounds(b, true);
        return GlassComposeRows.radii(p.approximate(0.25f), b.left, b.top, b.right, b.bottom);
    }

    private static Path bubble(float l, float t, float r, float b, float tl, float tr, float br, float bl) {
        Path p = new Path();
        p.addRoundRect(new RectF(l, t, r, b), new float[]{tl, tl, tr, tr, br, br, bl, bl}, Path.Direction.CW);
        return p;
    }

    @Test
    public void readsTheCornersOfAGroupedBubble() {
        assertArrayEquals(new float[]{54, 54, 12, 54}, read(bubble(0, 0, 480, 120, 54, 54, 12, 54)), 3f);
        assertArrayEquals(new float[]{12, 54, 54, 12}, read(bubble(30, 7, 700, 300, 12, 54, 54, 12)), 3f);
        assertArrayEquals("a pill", new float[]{30, 30, 30, 30}, read(bubble(0, 0, 90, 60, 30, 30, 30, 30)), 1f);
        assertArrayEquals("no corners", new float[]{0, 0, 0, 0}, read(bubble(0, 0, 90, 60, 0, 0, 0, 0)), 0.1f);
    }

    @Test
    public void leavesOtherShapesAlone() {
        Path star = new Path();
        star.moveTo(50, 0);
        star.lineTo(100, 100);
        star.lineTo(0, 40);
        star.lineTo(100, 40);
        star.lineTo(0, 100);
        star.close();
        assertNull(read(star));
        Path tail = bubble(0, 0, 400, 120, 50, 50, 50, 50);
        tail.addRect(380, 100, 440, 120, Path.Direction.CW);
        assertNull("a bubble with a tail", read(tail));
        assertNull(GlassComposeRows.radii(null, 0, 0, 10, 10));
    }

    @Test
    public void addsUpWhereNestedNodesAre() {
        RenderNode outer = new RenderNode("outer"), inner = new RenderNode("inner");
        outer.setPosition(10, 20, 500, 200);
        inner.setPosition(0, 0, 300, 100);
        inner.setTranslationX(40);
        inner.setTranslationY(-4);
        Object root = new Object();
        Map<Object, GlassComposeRows.Edge> edges = new HashMap<>();
        edges.put(outer, new GlassComposeRows.Edge(root, 5, 0));
        edges.put(inner, new GlassComposeRows.Edge(outer, 100, 8));
        assertNotNull(edges.get(inner));
        assertArrayEquals(new float[]{155, 24}, GlassComposeRows.offset(inner, edges), 0.01f);
        assertArrayEquals("drawn on the row's own canvas", new float[]{0, 0}, GlassComposeRows.offset(root, edges), 0f);
    }
}
