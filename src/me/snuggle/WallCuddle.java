package me.snuggle;

import org.joml.Vector3f;

/**
 * The sit-up pile against a headboard wall.
 * Roles: 0 leans on the wall, 1 lies with their head in that lap,
 * 2 sleeps on their shoulder, 3 curls up against the one lying down,
 * 4 lies in the shoulder sleeper's lap and 5 curls up against them.
 */
final class WallCuddle {
    record Spot(Vector3f feet, float yaw, Pose pose) {}

    private static Vector3f forward(float yaw) {
        double r = Math.toRadians(yaw);
        return new Vector3f((float) -Math.sin(r), 0, (float) Math.cos(r));
    }

    private static Vector3f right(float yaw) {
        double r = Math.toRadians(yaw);
        return new Vector3f((float) -Math.cos(r), 0, (float) -Math.sin(r));
    }

    /**
     * @param bed  middle of the sitter's headboard-side bed block, at lying height
     * @param yaw  facing the foot of the bed
     * @param side +1 if the lap sleeper stretches out to the sitter's right, -1 for left
     * @param wide there's a second bed on that side
     */
    static Spot spot(int role, int side, boolean wide, boolean shoulderTaken, Vector3f bed, float yaw, float t) {
        float angle = wide ? 50 : 18;                   // diagonal across two beds, or down a single one
        Vector3f fwd = forward(yaw), rt = right(yaw);
        Vector3f sitter = new Vector3f(bed).add(new Vector3f(fwd).mul(-0.25f))
                .add(new Vector3f(rt).mul(side * (wide ? 0.3f : 0)));
        float lapYaw = yaw + angle * side;
        Vector3f lapDir = forward(lapYaw);
        // neck over the near thigh, hips one torso length further along
        Vector3f lap = new Vector3f(sitter).add(new Vector3f(fwd).mul(0.3f))
                .add(new Vector3f(rt).mul(side * 0.22f)).add(new Vector3f(lapDir).mul(0.7f));
        // 4 and 5 are the mirror image of 1 and 3, using the shoulder sleeper's lap
        if (role >= 4) {
            Vector3f other = new Vector3f(sitter).add(new Vector3f(rt).mul(-side * 0.66f));
            lapYaw = yaw - angle * side;
            lapDir = forward(lapYaw);
            lap = new Vector3f(other).add(new Vector3f(fwd).mul(0.3f))
                    .add(new Vector3f(rt).mul(-side * 0.22f)).add(new Vector3f(lapDir).mul(0.7f));
            if (role == 4) return new Spot(lap, lapYaw, Anims.wallLap(-side, t));
        }
        return switch (role) {
            case 0 -> new Spot(sitter, yaw, Anims.wallSitter(side, shoulderTaken, t));
            case 1 -> new Spot(lap, lapYaw, Anims.wallLap(side, t));
            case 2 -> new Spot(new Vector3f(sitter).add(new Vector3f(rt).mul(-side * 0.66f)), yaw,
                    Anims.wallShoulder(side, t));
            default -> {
                // beside the lap sleeper, on the side facing the foot of the bed
                Vector3f out = new Vector3f(fwd).sub(new Vector3f(lapDir).mul(fwd.dot(lapDir))).normalize();
                int toward = right(lapYaw).dot(out) <= 0 ? 1 : -1;
                yield new Spot(new Vector3f(lap).add(out.mul(0.46f)).add(new Vector3f(lapDir).mul(0.5f)), lapYaw, Anims.bedJoin(toward, 0, t, 1000));
            }
        };
    }
}
