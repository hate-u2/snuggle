package me.snuggle;

/** Six-limb (R6 style) pose. Angles in degrees, offsets in blocks. Plain data, no Bukkit. */
public final class Pose implements Cloneable {
    // hips: sideways (+ = own right), height above feet, forward
    public float x, y = 0.7f, f;
    public float turn, pitch, roll;                 // whole body: turn right, tip backwards, tip to own left
    public float wrist;                             // held weapon: 0 = along the arm, 90 = square to it
    public float lean, side, twist;                 // torso: forward, toward own right, turn right
    public float headDown, headSide, headTurn;
    public float rArm, rOut, rTwist, lArm, lOut, lTwist;
    public float rBack, rDrop, lBack, lDrop;        // arms may float off the shoulder
    public float rLeg, rLegOut, lLeg, lLegOut;

    public float rWrap, lWrap;                      // arms swing in toward the middle, to hold someone
    public float rSpread, lSpread;                  // shoulders moved outward, for wider hugs
    public float legBack;                           // both hips shifted behind the body (+) or in front (-)

    public Pose copy() {
        try { return (Pose) clone(); } catch (CloneNotSupportedException e) { throw new AssertionError(e); }
    }

    public static Pose lerp(Pose a, Pose b, float t) {
        Pose o = new Pose();
        try {
            for (var fd : Pose.class.getFields()) {
                float u = fd.getFloat(a);
                fd.setFloat(o, u + (fd.getFloat(b) - u) * t);
            }
        } catch (IllegalAccessException e) { throw new AssertionError(e); }
        return o;
    }
}
