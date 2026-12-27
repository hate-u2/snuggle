package me.snuggle;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Forward kinematics for the eleven-part player puppet. */
public final class Rig {
    public enum Part {
        HEAD("head", 0), RIGHT_ARM("right_arm", -256), LEFT_ARM("left_arm", -512), TORSO("torso", -768),
        RIGHT_LEG("right_leg", -1024), LEFT_LEG("left_leg", -1280);
        public final String model;
        public final int offset;   // read by the resource pack shader to pick the skin region
        Part(String model, int offset) { this.model = model; this.offset = offset; }
    }

    public record Joint(Vector3f pos, Quaternionf rot) {}

    private static float r(float deg) { return (float) Math.toRadians(deg); }

    private static Vector3f at(Vector3f origin, Quaternionf q, float x, float y, float z) {
        return q.transform(new Vector3f(x, y, z)).add(origin);
    }

    /**
     * @param feet world position under the puppet
     * @param yaw  Minecraft yaw the puppet faces
     * @return joints in Part order, world space
     */
    public static Joint[] solve(Pose p, Vector3f feet, float yaw) {
        Quaternionf face = new Quaternionf().rotationY(r(180 - yaw));
        Vector3f hips = at(feet, face, p.x, p.y, -p.f);
        Quaternionf root = new Quaternionf(face).rotateZ(r(p.roll)).rotateX(r(p.pitch)).rotateY(r(-p.turn));
        Quaternionf torso = new Quaternionf(root).rotateY(r(-p.twist)).rotateX(r(-p.lean)).rotateZ(r(-p.side));
        Vector3f neck = at(hips, torso, 0, 0.7f, 0);
        Quaternionf head = new Quaternionf(torso).rotateY(r(-p.headTurn)).rotateX(r(-p.headDown)).rotateZ(r(-p.headSide));

        Joint[] out = new Joint[Part.values().length];
        out[Part.HEAD.ordinal()] = new Joint(neck, head);
        out[Part.TORSO.ordinal()] = new Joint(neck, torso);
        arm(out, Part.RIGHT_ARM, neck, torso, 1, p.rArm, p.rOut, p.rTwist, p.rBack, p.rDrop, p.rWrap, p.rSpread);
        arm(out, Part.LEFT_ARM, neck, torso, -1, p.lArm, p.lOut, p.lTwist, p.lBack, p.lDrop, p.lWrap, p.lSpread);
        leg(out, Part.RIGHT_LEG, hips, root, 1, p.rLeg, p.rLegOut, p.legBack);
        leg(out, Part.LEFT_LEG, hips, root, -1, p.lLeg, p.lLegOut, p.legBack);
        return out;
    }

    private static void arm(Joint[] out, Part part, Vector3f neck, Quaternionf torso, int s,
                            float swing, float outward, float twist, float back, float drop, float wrap, float spread) {
        // a raised arm sits a little lower so it doesn't cut through the head
        float raised = Math.min(1, Math.max(Math.abs(swing), Math.abs(outward)) / 90);
        Vector3f shoulder = at(neck, torso, s * (0.25f + spread), -drop - 0.11f * raised, back);
        Quaternionf q = new Quaternionf(torso).rotateY(r(s * wrap)).rotateZ(r(s * outward)).rotateX(r(swing)).rotateY(r(s * twist));
        out[part.ordinal()] = new Joint(shoulder, q);
    }

    private static void leg(Joint[] out, Part part, Vector3f hips, Quaternionf root, int s,
                            float swing, float outward, float back) {
        Quaternionf q = new Quaternionf(root).rotateZ(r(s * outward)).rotateX(r(swing));
        out[part.ordinal()] = new Joint(at(hips, root, s * 0.125f, 0, back), q);
    }
}
