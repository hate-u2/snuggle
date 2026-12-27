package me.snuggle;

import java.lang.reflect.Field;

/**
 * Animator-style polish on top of the choreography, one per puppet.
 * Each body part chases its target on its own soft spring, so the torso leads, arms follow
 * and the head settles last, with a tiny overshoot. Legs and root stay exact so feet don't slide.
 */
public final class Motion {
    private static final Field[] FIELDS = Pose.class.getFields();
    private final float[] value = new float[FIELDS.length];
    private final float[] speed = new float[FIELDS.length];
    private boolean started;

    /**
     * @param snap  1 = relaxed, higher = tighter (for quick moves like the dap)
     * @param idle  add breathing and weight shift (off for lying poses that must stay in contact)
     * @param tick  any steadily rising counter
     */
    public Pose step(Pose target, float snap, boolean idle, int tick, int actor) {
        Pose out = target.copy();
        try {
            for (int i = 0; i < FIELDS.length; i++) {
                Field f = FIELDS[i];
                float goal = f.getFloat(target);
                float stiff, damp;
                switch (f.getName()) {
                    case "lean", "side", "twist" -> { stiff = 0.34f; damp = 0.55f; }
                    case "headDown", "headSide", "headTurn" -> { stiff = 0.19f; damp = 0.62f; }
                    case "wrist", "rArm", "rOut", "rTwist", "lArm", "lOut", "lTwist", "rWrap", "lWrap" -> { stiff = 0.26f; damp = 0.58f; }
                    case "rBack", "rDrop", "lBack", "lDrop", "rSpread", "lSpread" -> { stiff = 0.34f; damp = 0.5f; }
                    default -> { stiff = 0; damp = 0; }     // hips, legs, whole body: exact
                }
                if (!started || stiff == 0) {
                    value[i] = goal;
                    speed[i] = 0;
                } else {
                    speed[i] = (speed[i] + (goal - value[i]) * Math.min(0.6f, stiff * snap)) * damp;
                    value[i] += speed[i];
                }
                f.setFloat(out, value[i]);
            }
        } catch (IllegalAccessException e) { throw new AssertionError(e); }
        started = true;

        if (idle) {
            float t = tick + actor * 23;                        // the two never breathe in sync
            float breath = (float) Math.sin(t * Math.PI / 36);
            float sway = (float) Math.sin(t * Math.PI / 67);
            out.lean += 0.9f * breath;
            out.headDown -= 0.7f * (float) Math.sin((t - 7) * Math.PI / 36);
            out.rOut += 1.2f * breath;
            out.lOut += 1.2f * breath;
            out.side += 0.7f * sway;
            out.headSide -= 0.5f * sway;
        }
        return out;
    }
}
