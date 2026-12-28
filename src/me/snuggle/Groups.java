package me.snuggle;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * Where everyone goes in a group bed cuddle. The couple stays in the middle, others lie in
 * columns beside them: column +1/+2 is on the couple's right, -1/-2 on their left.
 * Level 0 is on the mattress, level 1 lies on top of that person.
 */
final class Groups {
    static final float SPACING = 0.84f;

    private static Vector3f right(float yaw) {
        double r = Math.toRadians(yaw);
        return new Vector3f((float) -Math.cos(r), 0, (float) -Math.sin(r));
    }

    static WallCuddle.Spot bed(int column, int level, boolean topped, Vector3f couple, float yaw, float t) {
        int toward = column > 0 ? -1 : 1;               // +1 = the couple is on my right
        Vector3f feet = new Vector3f(couple).add(right(yaw).mul(column * SPACING));
        float turn = yaw + toward * 9;                  // heads together, feet apart
        if (level == 1) return new WallCuddle.Spot(feet, turn + 180, Anims.bed(1, toward, t));
        Pose pose = topped ? Anims.bed(0, toward, t) : Anims.bedSide(toward, t, Math.abs(column));
        return new WallCuddle.Spot(feet, turn, pose);
    }

    /** The full group for a preview name such as bed5 or wall3, facing `yaw` from the couple's spot. */
    static List<WallCuddle.Spot> spots(String name, Vector3f couple, float yaw, float t) {
        List<WallCuddle.Spot> out = new ArrayList<>();
        if (name.equals("piggyback")) {                 // a stand-in carrier, then the rider
            Vector3f ground = new Vector3f(couple).add(new Vector3f(0, -0.1f, 0));
            out.add(new WallCuddle.Spot(ground, yaw, new Pose()));
            out.add(new WallCuddle.Spot(ground, yaw, Anims.piggyback(t)));
            return out;
        }
        int n = name.startsWith("wall") ? name.charAt(4) - '0' : 0;
        if (name.startsWith("wall")) {
            for (int role = 0; role < n; role++)
                out.add(WallCuddle.spot(role, 1, true, n > 2, couple, yaw, t));
            return out;
        }
        // {column, level} for each person after the couple
        int[][] places = switch (name) {
            case "bed" -> new int[0][];
            case "bed3" -> new int[][]{{1, 0}};
            case "bed4" -> new int[][]{{1, 0}, {-1, 0}};
            case "bed4row" -> new int[][]{{1, 0}, {2, 0}};
            case "bed5" -> new int[][]{{1, 0}, {-1, 0}, {1, 1}};
            default -> new int[][]{{1, 0}, {-1, 0}, {1, 1}, {-1, 1}};
        };
        for (int i = 0; i < 2; i++) out.add(new WallCuddle.Spot(new Vector3f(couple), i == 0 ? yaw : yaw + 180,
                Anims.bed(i, 1, t)));
        for (int[] place : places) {
            boolean topped = false;
            for (int[] o : places) topped |= o[0] == place[0] && o[1] == 1;
            out.add(bed(place[0], place[1], topped, couple, yaw, t));
        }
        return out;
    }
}
