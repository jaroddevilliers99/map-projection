import com.tablemap3d.core.*;
import java.util.*;

public class CoreTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("ok  " + what); }

    public static void main(String[] args) {
        var g = Layout.grid(0, 0, 0, 1, 0, 0, 0, 0, 0, 0);
        check(g.worldX(0) == -63 && g.worldX(63) == 63, "zoom 1 covers exactly the map");
        var z = Layout.grid(0, 0, 0, 2, 0, 0, 0, 0, 0, 0);
        check(z.worldX(0) == -32 && z.worldX(63) == 31, "zoom 2 shows the centre half");
        var out = Layout.grid(0, 0, 0, 0.5, 0, 0, 0, 0, 0, 0);
        check(!out.inside(out.worldX(0), 0) && out.inside(0, 0), "zooming out leaves a margin inside the frame");
        var zoomIn = Layout.grid(0, 0, 0, 4, 0, 0, 0, 0, 0, 0);
        check(out.step() > zoomIn.step() && Math.abs(Layout.verticalStep(0) - 1.0) < 1e-9,
                "zoom changes horizontal detail without changing vertical map scale");
        check(Math.abs(Layout.verticalStep(1) - 2.0) < 1e-9,
                "vertical projection scale follows the vanilla map scale");

        var a = Layout.grid(0, 0, 1, 1, 0, 0, 0, 2, 0, 2);
        var b = Layout.grid(0, 0, 1, 1, 1, 0, 0, 2, 0, 2);
        check(Math.abs(a.originX() + 64 * a.step() - b.originX()) < 1e-9, "3x3 tiles join with no gap");
        var za = Layout.grid(0, 0, 0, 4, 0, 1, 0, 2, 0, 2);
        var zb = Layout.grid(0, 0, 0, 4, 1, 1, 0, 2, 0, 2);
        check(Math.abs(za.originX() + 64 * za.step() - zb.originX()) < 1e-9, "zoomed 3x3 is still continuous");
        check(Math.abs(zb.originX() + 32 * zb.step() - 128) < 1e-9, "3x3 zooms about the table centre");

        check(Arrays.equals(Layout.tableToMap(1, 0, 1), new int[]{0, -1}), "turned map: east side of table is map north");
        check(Arrays.equals(Layout.tableToMap(3, 2, 4), new int[]{3, 2}), "four turns is no turn");

        TileData t = new TileData();
        t.runs[0] = new TileData.Run[]{new TileData.Run(150, 152, 7), new TileData.Run(-64, 70, 1)};
        t.runs[5] = new TileData.Run[0];
        TileData back = TileData.decode(t.encode());
        check(Arrays.equals(back.runs[0], t.runs[0]) && back.runs[5].length == 0 && back.runs[1] == null, "data round trip");

        int layer = TileData.COLUMNS;
        int[] low = Voxelizer.voxelize(t, 64, 1, (s, bi) -> s);
        check(low[0] == 1 && low[layer * 5] == 1 && low[layer * 6] == 0, "house level: ground to y69, sky base is above window");
        int[] sky = Voxelizer.voxelize(t, 140, 1, (s, bi) -> s);
        check(sky[0] == 0 && sky[layer * 10] == 7 && sky[layer * 12] == 0, "sky base level: only the floating base");
        int[] tall = Voxelizer.voxelize(t, -64, 1, (s, bi) -> s);
        check(tall.length == layer * Layout.MAX_LAYERS, "height is hard capped");

        int r = Layout.RES, h = Layout.MAX_LAYERS;
        int[] vox = new int[layer * h];
        Arrays.fill(vox, 0, layer, 3);
        var flatBoxes = Boxes.merge(vox, r, h);
        int flatVolume = flatBoxes.stream().mapToInt(box -> (box.x1()-box.x0()) * (box.y1()-box.y0()) * (box.z1()-box.z0())).sum();
        check(flatVolume == r * r && flatBoxes.stream().allMatch(box ->
                box.x1()-box.x0() <= Boxes.MAX_BOX_EDGE && box.y1()-box.y0() <= Boxes.MAX_BOX_EDGE &&
                box.z1()-box.z0() <= Boxes.MAX_BOX_EDGE), "flat ground uses bounded, non-stretched display boxes");

        Random random = new Random(1);
        for (int zz = 0; zz < r; zz++) for (int xx = 0; xx < r; xx++) {
            int top = 1 + random.nextInt(6);
            for (int y = 0; y < h; y++) vox[xx + r * (zz + r * y)] = y < top ? 1 + (y == top - 1 ? 1 : 0) : 0;
        }
        var boxes = Boxes.merge(vox, r, h);
        int[] painted = new int[vox.length];
        for (var bx : boxes) for (int y = bx.y0(); y < bx.y1(); y++) for (int zz = bx.z0(); zz < bx.z1(); zz++)
            for (int xx = bx.x0(); xx < bx.x1(); xx++) painted[xx + r * (zz + r * y)] = bx.key();
        boolean same = true;
        for (int i = 0; i < vox.length; i++) {
            if ((vox[i] == 0) != (painted[i] == 0)) same = false;
            int y = i / layer;
            boolean top = y == h - 1 || vox[i + layer] == 0;
            if (top && vox[i] != painted[i]) same = false;
        }
        boolean bounded = boxes.stream().allMatch(box -> box.x1()-box.x0() <= Boxes.MAX_BOX_EDGE &&
                box.y1()-box.y0() <= Boxes.MAX_BOX_EDGE && box.z1()-box.z0() <= Boxes.MAX_BOX_EDGE);
        check(same && bounded, "boxes preserve voxel coverage, top colours and bounded proportions (" + boxes.size() + " boxes)");

        int[] half = Boxes.downsample(vox, 2);
        check(half.length == (r / 2) * (r / 2) * (h / 2), "coarse level for big tables");
        var turned = Boxes.rotate(new Boxes.Box(0, 0, 0, 2, 1, 1, 1), 1, r);
        check(turned.x0() == r - 1 && turned.x1() == r && turned.z0() == 0 && turned.z1() == 2, "rotation stays inside the frame");
        check(h / (double) r <= 0.5, "model relief is contained within a half-block slab");
    }
}
