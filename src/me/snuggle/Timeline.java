package me.snuggle;

import me.snuggle.FinisherAnims.From;
import me.snuggle.FinisherAnims.Weapon;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One whole finisher, worked out before it plays. Plain data, no Bukkit.
 * The killer's distance is measured from the poses themselves, so the blade and the boot
 * always reach the body whatever direction the hit came from.
 * <p>
 * Everything is in stage space: the victim starts at the origin and the killer's blow travels along +Z
 * (yaw 0), which makes -X the killer's right.
 */
public final class Timeline {
    public static final class Frame {
        public Pose killer, victim;
        public Vector3f killerFeet, victimFeet;
        public float killerYaw, victimYaw;
        public Vector3f weapon;          // middle of the sprite
        public Quaternionf aim;          // +Z runs up the handle, +X is the cutting side
        public Vector3f tip;
    }

    public final Weapon weapon;
    public final From from;
    public final int approach;
    public final Frame[] frames;
    /** How far behind the victim the killer stands for the blow. */
    public float stance;

    /** Yaw the victim ends up facing, relative to the blow. */
    public static float yawFor(From from) {
        return switch (from) { case FRONT -> 180; case BACK -> 0; case LEFT -> -90; case RIGHT -> 90; };
    }

    /**
     * @param start     where the killer is now, in stage space
     * @param killerYaw killer's yaw now, relative to the blow
     * @param victimYaw victim's body yaw now, relative to the blow
     */
    public Timeline(Weapon weapon, From from, Vector3f start, float killerYaw, float victimYaw, float victimHeight) {
        this.weapon = weapon;
        this.from = from;
        float walkDistance = (float) Math.hypot(start.x, start.z + 1.2f);
        // a mace comes from above, so there's no walking up: it opens already in the air
        this.approach = weapon == Weapon.MACE ? 0 : Math.round(Math.max(10, Math.min(22, walkDistance / 0.11f)));
        this.frames = new Frame[approach + weapon.length];

        // ---- poses, with the same follow-through the other animations use
        Motion km = new Motion(), vm = new Motion();
        for (int i = 0; i < frames.length; i++) {
            float t = i - approach;
            Frame f = frames[i] = new Frame();
            // swings stay exact so they connect (the springs overshoot on fast moves); only the head trails
            f.killer = t < 0 ? FinisherAnims.rest() : FinisherAnims.killer(weapon, t);
            Pose loose = km.step(f.killer, 1.8f, false, i, 0);
            f.killer.headDown = loose.headDown;
            f.killer.headTurn = loose.headTurn;
            f.killer.headSide = loose.headSide;
            f.victim = vm.step(FinisherAnims.victim(weapon, from, t), 1.8f, false, i, 1);
            float calm = t < 0 ? 1 : 1 - FinisherAnims.ease(t, 0, 8);
            float breath = (float) Math.sin(i * Math.PI / 30);
            f.victim.lean += 0.9f * breath * calm;
            f.killer.lean += 0.9f * (float) Math.sin((i + 23) * Math.PI / 30) * calm;
        }

        // ---- where to stand, measured at the moment of contact
        Frame at = frames[approach + weapon.impact];
        Vector3f tip = tip(at.killer);
        Vector3f aimAt = new Vector3f(0, 0, 0);
        float sink = switch (weapon) { case SWORD -> 0.34f; case SPEAR -> 0.36f; case PICKAXE -> 0.2f;
            case AXE -> 0.14f; default -> 0.05f; };
        float air = weapon == Weapon.MACE ? FinisherAnims.MACE_CONTACT : 0;
        float surface = surface(at.victim, yawFor(from), new Vector3f(aimAt.x, tip.y + air, 0), side());
        stance = tip.z - (surface + sink);
        float lateral = -tip.x;          // shift sideways so the blade lands in the middle of them

        // ---- the sword's kick needs its own distance
        float kickStance = stance, kickLateral = lateral;
        if (weapon == Weapon.SWORD) {
            Frame k = frames[approach + weapon.finish];
            Vector3f foot = foot(k.killer);
            float body = surface(k.victim, yawFor(from), new Vector3f(0, foot.y, 0), side());
            kickStance = foot.z - (body + 0.04f);
            kickLateral = -foot.x;
        }

        // ---- the mace's second blow has to find them on the floor
        float againStance = 0, againLateral = 0;
        if (weapon == Weapon.MACE) {
            Frame g = frames[approach + FinisherAnims.MACE_AGAIN - 2];
            Rig.Joint chest = Rig.solve(g.victim, ORIGIN, yawFor(from))[Rig.Part.TORSO.ordinal()];
            Vector3f middle = chest.rot().transform(new Vector3f(0, -0.25f, 0)).add(chest.pos());
            Vector3f reach = tip(frames[approach + FinisherAnims.MACE_AGAIN].killer);
            againStance = reach.z - middle.z;
            againLateral = middle.x - reach.x;
        }

        Vector3f was = null;
        float walked = 0;
        Vector3f grabbed = null, carried = new Vector3f();
        for (int i = 0; i < frames.length; i++) {
            float t = i - approach;
            Frame f = frames[i];

            // ---- killer position: walk in, then the few steps the move needs
            Vector3f spot = new Vector3f(lateral, 0, -stance);
            if (weapon == Weapon.SWORD) spot.lerp(new Vector3f(kickLateral, 0, -kickStance), FinisherAnims.ease(t, 42, 57));
            if (weapon == Weapon.SHOVEL) spot.lerp(new Vector3f(lateral * 0.3f, 0, -0.45f), FinisherAnims.ease(t, 46, 64));
            if (weapon == Weapon.MACE) {
                f.killerFeet = dive(t, spot, start.y);
                f.killerFeet.lerp(new Vector3f(againLateral, f.killerFeet.y, -againStance),
                        FinisherAnims.ease(t, 37, 54));
                f.killerYaw = 0;
            } else {
                f.killerFeet = new Vector3f(start).lerp(spot, FinisherAnims.ease(i, 0, approach));
                f.killerYaw = turn(killerYaw, 0, FinisherAnims.ease(i, 0, approach * 0.7f));
            }

            // ---- legs swing with the distance actually covered
            if (was != null && (weapon != Weapon.MACE || t > weapon.impact + 6)) {
                float step = (float) Math.hypot(f.killerFeet.x - was.x, f.killerFeet.z - was.z);
                walked += step;
                float amount = Math.min(1, step / 0.07f);
                float swing = 30 * amount * (float) Math.sin(walked / 0.7f * Math.PI);
                f.killer.rLeg += swing; f.killer.lLeg -= swing;
                f.killer.rArm -= swing * 0.35f; f.killer.lArm += swing * 0.6f;
                f.killer.y -= 0.7f * (1 - (float) Math.cos(Math.toRadians(swing))) * 0.6f;
                f.killer.lean += 4 * amount;
            }
            was = f.killerFeet;

            // ---- victim: turns smoothly to meet the blow, drops if they were mid-jump
            f.victimYaw = turn(victimYaw, yawFor(from), FinisherAnims.ease(i, 0, Math.max(14, approach + 4)));
            f.victimFeet = new Vector3f(0, victimHeight * (1 - FinisherAnims.ease(i, 0, 7)), 0);

            weaponAt(f);

            // ---- the spear carries whoever is on it
            if (weapon == Weapon.SPEAR && t >= weapon.impact) {
                if (t <= letGo()) {
                    // keep the same spot in their chest on the same spot of the shaft
                    Rig.Joint chest = torso(f);
                    if (grabbed == null) {
                        Vector3f point = new Vector3f(f.tip).sub(f.aim.transform(new Vector3f(0, 0, 0.3f)));
                        grabbed = new Quaternionf(chest.rot()).invert().transform(point.sub(chest.pos()));
                    }
                    Vector3f held = chest.rot().transform(new Vector3f(grabbed)).add(chest.pos());
                    carried = new Vector3f(f.tip).sub(f.aim.transform(new Vector3f(0, 0, 0.3f))).sub(held);
                    carried.y = Math.max(0, carried.y);
                }
                float drop = Math.max(0, Math.min(1, (t - letGo()) / 11f));         // falls, faster and faster
                f.victimFeet.add(new Vector3f(carried).mul(1 - drop * drop));
            }
        }
        bury();
    }

    private float letGo() { return weapon.finish - 5; }

    /** After the blow the weapon goes where the body goes (the axe only until it is wrenched out). */
    private void bury() {
        if (!weapon.stays() && weapon != Weapon.AXE) return;
        // the spear is only left behind once the killer lets go of it
        int hit = approach + (weapon == Weapon.SPEAR ? (int) letGo() : weapon.impact);
        Frame h = frames[hit];
        Rig.Joint torso = torso(h);
        Quaternionf inverse = new Quaternionf(torso.rot()).invert();
        Vector3f at = inverse.transform(new Vector3f(h.weapon).sub(torso.pos()));
        Quaternionf rot = new Quaternionf(inverse).mul(h.aim);
        for (int i = hit; i < frames.length; i++) {
            Frame f = frames[i];
            float free = weapon == Weapon.AXE ? FinisherAnims.ease(i - approach, weapon.finish - 8, weapon.finish) : 0;
            if (free >= 1) break;
            Rig.Joint now = torso(f);
            f.weapon = now.rot().transform(new Vector3f(at)).add(now.pos()).lerp(f.weapon, free);
            f.aim = new Quaternionf(now.rot()).mul(rot).slerp(f.aim, free);
            f.tip = f.aim.transform(new Vector3f(0, 0, weapon.reach() - weapon.grip)).add(f.weapon);
        }
    }

    private static Rig.Joint torso(Frame f) {
        return Rig.solve(f.victim, f.victimFeet, f.victimYaw)[Rig.Part.TORSO.ordinal()];
    }

    /** The mace drop: hangs a moment up high, then comes down faster and faster onto the spot. */
    private Vector3f dive(float t, Vector3f spot, float height) {
        float u = Math.max(0, Math.min(1, t / weapon.impact));
        float contact = FinisherAnims.MACE_CONTACT;
        float y = t <= weapon.impact ? contact + (height - contact) * (1 - (float) Math.pow(u, 2.4))
                : contact * (1 - FinisherAnims.ease(t, weapon.impact, weapon.impact + 5));
        return new Vector3f(spot.x, y, spot.z - 1.1f * (1 - u));
    }

    private static float turn(float from, float to, float t) {
        float d = ((to - from) % 360 + 540) % 360 - 180;
        return from + d * t;
    }

    // ------------------------------------------------------------ the weapon

    private static final Vector3f ORIGIN = new Vector3f();

    /** Puts the weapon in the killer's right hand. */
    private void weaponAt(Frame f) {
        Rig.Joint arm = Rig.solve(f.killer, f.killerFeet, f.killerYaw)[Rig.Part.RIGHT_ARM.ordinal()];
        Vector3f hand = arm.rot().transform(new Vector3f(0, -0.58f, 0)).add(arm.pos());
        double w = Math.toRadians(f.killer.wrist + f.killer.lean);    // a leaning torso must not dip the blade
        Vector3f dir = arm.rot().transform(new Vector3f(0, (float) -Math.cos(w), (float) -Math.sin(w)));
        Vector3f edge = arm.rot().transform(new Vector3f(0, (float) -Math.sin(w), (float) Math.cos(w)));
        Vector3f flat = new Vector3f(dir).cross(edge);
        f.aim = new Quaternionf().setFromNormalized(new Matrix3f(edge, flat, dir));
        f.weapon = new Vector3f(dir).mul(weapon.grip).add(hand);
        f.tip = new Vector3f(dir).mul(weapon.reach()).add(hand);
    }

    /** Weapon tip relative to the killer's feet, facing +Z. */
    private Vector3f tip(Pose p) {
        Frame f = new Frame();
        f.killer = p;
        f.killerFeet = ORIGIN;
        f.killerYaw = 0;
        weaponAt(f);
        return f.tip;
    }

    /** Sole of the right boot, relative to the killer's feet. */
    public static Vector3f foot(Pose p) {
        Rig.Joint leg = Rig.solve(p, ORIGIN, 0)[Rig.Part.RIGHT_LEG.ordinal()];
        return leg.rot().transform(new Vector3f(0, -0.7f, 0)).add(leg.pos());
    }

    // ------------------------------------------------------------ the body

    /** Box of each part around its joint: x, y, z from then to. */
    static float[] box(Rig.Part part) {
        return switch (part) {
            case HEAD -> new float[]{-0.235f, 0, -0.235f, 0.235f, 0.47f, 0.235f};
            case TORSO -> new float[]{-0.235f, -0.7f, -0.117f, 0.235f, 0, 0.117f};
            case RIGHT_ARM -> new float[]{-0.02f, -0.6f, -0.117f, 0.215f, 0.11f, 0.117f};
            case LEFT_ARM -> new float[]{-0.215f, -0.6f, -0.117f, 0.02f, 0.11f, 0.117f};
            default -> new float[]{-0.117f, -0.7f, -0.117f, 0.117f, 0, 0.117f};
        };
    }

    private boolean side() { return from == From.LEFT || from == From.RIGHT; }

    public static boolean inside(Rig.Joint[] body, Vector3f point, boolean arms) {
        for (Rig.Part part : Rig.Part.values()) {
            if (!arms && (part == Rig.Part.RIGHT_ARM || part == Rig.Part.LEFT_ARM)) continue;
            Rig.Joint j = body[part.ordinal()];
            Vector3f l = new Quaternionf(j.rot()).invert().transform(new Vector3f(point).sub(j.pos()));
            float[] b = box(part);
            if (l.x >= b[0] && l.y >= b[1] && l.z >= b[2] && l.x <= b[3] && l.y <= b[4] && l.z <= b[5]) return true;
        }
        return false;
    }

    /** First point along +Z, at this height, where the victim's body starts. */
    private static float surface(Pose victim, float yaw, Vector3f at, boolean arms) {
        Rig.Joint[] body = Rig.solve(victim, ORIGIN, yaw);
        // try the exact height, then close by, in case it falls between two parts
        for (float nudge : new float[]{0, -0.1f, 0.1f, -0.25f, 0.25f, -0.4f}) {
            for (float z = -1f; z < 0.6f; z += 0.01f)
                if (inside(body, new Vector3f(at.x, at.y + nudge, z), arms)) return z;
        }
        return -0.12f;
    }
}
