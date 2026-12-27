package me.snuggle;

/**
 * Choreography for the weapon finishers. Plain data, no Bukkit.
 * Times are ticks counted from the moment the killer has walked into place.
 * Weapon elevation (0 = level, forward) is rArm + wrist - 90.
 */
public final class FinisherAnims {
    /**
     * @param impact the blow lands
     * @param finish the body starts to go down
     * @param length end of the cutscene
     */
    public enum Weapon {
        SWORD(30, 66, 122, "Run through by ", "Backstabbed by ", 0.42f, 1f),
        AXE(30, 56, 112, "Cleaved by ", "Cleaved by ", 0.40f, 1f),
        PICKAXE(48, 52, 108, "Mined by ", "Mined by ", 0.40f, 1f),
        SHOVEL(26, 30, 118, "Buried by ", "Buried by ", 0.40f, 1.05f),
        MACE(30, 34, 112, "Crushed by ", "Crushed by ", 0.42f, 1.15f),
        SPEAR(28, 62, 116, "Skewered by ", "Skewered by ", 0.42f, 1.1f);

        public final int impact, finish, length;
        public final String front, behind;
        /** Distance from the hand to the middle of the sprite, and how big the sprite is drawn. */
        public final float grip, scale;

        Weapon(int impact, int finish, int length, String front, String behind, float grip, float scale) {
            this.impact = impact;
            this.finish = finish;
            this.length = length;
            this.front = front;
            this.behind = behind;
            this.grip = grip;
            this.scale = scale;
        }

        /** Distance from the hand to the business end. */
        public float reach() { return grip + 0.48f * scale; }

        /** Does the weapon stay buried in the body? */
        public boolean stays() { return this == SWORD || this == PICKAXE || this == SPEAR; }
    }

    /** Which side of the victim the killer is on. */
    public enum From { FRONT, BACK, LEFT, RIGHT }

    static float ease(float t, float from, float to) {
        float u = Math.max(0, Math.min(1, (t - from) / (to - from)));
        return u * u * u * (u * (u * 6 - 15) + 10);
    }

    static float hump(float t, float from, float to) {
        return t <= from || t >= to ? 0 : (float) Math.sin((t - from) / (to - from) * Math.PI);
    }

    public static Pose rest() {
        Pose p = new Pose();
        p.rOut = p.lOut = 3;
        p.rArm = 14;
        p.wrist = 72;
        return p;
    }

    private static Pose to(Pose from, Pose target, float t, float start, float end) {
        return Pose.lerp(from, target, ease(t, start, end));
    }

    // ================================================================ killer

    public static Pose killer(Weapon w, float t) {
        return switch (w) {
            case SWORD -> swordKiller(t);
            case AXE -> axeKiller(t);
            case PICKAXE -> pickKiller(t);
            case SHOVEL -> shovelKiller(t);
            case MACE -> maceKiller(t);
            case SPEAR -> spearKiller(t);
        };
    }

    private static Pose swordKiller(float t) {
        Pose p = rest();
        Pose draw = rest();                         // coil up
        draw.rArm = -40; draw.rOut = 14; draw.wrist = 130; draw.twist = 32; draw.lean = -6;
        draw.lArm = 45; draw.lOut = 12; draw.rLeg = -18; draw.lLeg = 22; draw.y = 0.66f;

        Pose stab = rest();                         // the whole body goes into it
        stab.rArm = 86; stab.rWrap = 16; stab.wrist = 4; stab.twist = -16; stab.lean = 18; stab.f = 0.16f;
        stab.lArm = -30; stab.lOut = 22; stab.rLeg = -28; stab.lLeg = 32; stab.y = 0.63f;

        Pose free = rest();                         // lets go of the hilt
        free.rArm = 30; free.lArm = -6; free.headDown = 8;

        Pose coil = rest();                         // knee up
        coil.rLeg = 45; coil.lean = -4; coil.rArm = -8; coil.lArm = 18; coil.rOut = 18; coil.lOut = 18;

        Pose kick = rest();                         // boot straight into them
        kick.rLeg = 94; kick.lLeg = -8; kick.lean = -22; kick.f = 0.14f;
        kick.rArm = -30; kick.lArm = 30; kick.rOut = 36; kick.lOut = 40; kick.headDown = 14;

        Pose after = rest();                        // looks down at them
        after.headDown = 26; after.lean = 6; after.rArm = after.lArm = 4;

        p = to(p, draw, t, 0, 18);
        p = to(p, stab, t, 22, 29);
        p = to(p, free, t, 40, 52);
        p = to(p, coil, t, 52, 61);
        p = to(p, kick, t, 61, 66);
        p = to(p, after, t, 74, 92);
        return p;
    }

    private static Pose axeKiller(float t) {
        Pose p = rest();
        Pose lift = rest();                         // both hands, right back over the head
        lift.rArm = 188; lift.lArm = 178; lift.rWrap = 10; lift.lWrap = 26; lift.wrist = 70;
        lift.lean = -16; lift.headDown = -6; lift.rLeg = -20; lift.lLeg = 20; lift.y = 0.66f;

        Pose chop = rest();
        chop.rArm = 82; chop.lArm = 74; chop.rWrap = 20; chop.lWrap = 34; chop.wrist = 26;
        chop.lean = 24; chop.headDown = 6; chop.rLeg = -26; chop.lLeg = 30; chop.y = 0.62f;

        Pose yank = rest();                         // rips it free
        yank.rArm = 70; yank.lArm = 35; yank.wrist = 60; yank.lean = -14; yank.twist = 24;
        yank.rLeg = -16; yank.lLeg = 14;

        Pose shoulder = rest();                     // rests it on the shoulder
        shoulder.rArm = 48; shoulder.wrist = 172; shoulder.rOut = 6; shoulder.headDown = 22; shoulder.lOut = 8;

        p = to(p, lift, t, 0, 20);
        p.lean -= 4 * hump(t, 18, 25);
        p = to(p, chop, t, 23, 29);
        p = to(p, yank, t, 48, 56);
        p = to(p, shoulder, t, 68, 88);
        return p;
    }

    private static Pose pickKiller(float t) {
        Pose p = rest();
        Pose up = rest();
        up.rArm = 168; up.wrist = 70; up.lean = -10; up.twist = 14; up.lArm = 30; up.rLeg = -12; up.lLeg = 14;

        Pose hit = rest();
        hit.rArm = 84; hit.wrist = 14; hit.rWrap = 16; hit.lean = 16; hit.twist = -12; hit.lArm = -18;
        hit.lOut = 14; hit.rLeg = -18; hit.lLeg = 22; hit.y = 0.66f;

        Pose big = up.copy();                       // the last one is a proper swing
        big.rArm = 200; big.twist = 34; big.lean = -18; big.lArm = 60; big.lOut = 24;

        Pose done = rest();
        done.rArm = done.lArm = 6; done.headDown = 24; done.lean = 6;

        p = to(p, up, t, 0, 12);                    // tap ... tap ... CRACK
        p = to(p, hit, t, 12, 17);
        p = to(p, up, t, 20, 26);
        p = to(p, hit, t, 26, 31);
        p = to(p, big, t, 33, 43);
        Pose deep = hit.copy();
        deep.lean = 24; deep.twist = -18; deep.f = 0.08f;
        p = to(p, deep, t, 43, 47);
        p = to(p, done, t, 56, 70);
        return p;
    }

    private static Pose shovelKiller(float t) {
        Pose p = rest();
        Pose wind = rest();                         // like a baseball bat
        wind.rArm = 100; wind.lArm = 92; wind.lWrap = 40; wind.rWrap = -16; wind.wrist = 30;
        wind.twist = 64; wind.lean = -4; wind.rLeg = -16; wind.lLeg = 18; wind.y = 0.66f; wind.headTurn = -30;

        Pose swing = rest();
        swing.rArm = 98; swing.lArm = 90; swing.rWrap = 24; swing.lWrap = 20; swing.wrist = 14;
        swing.twist = -8; swing.lean = 8; swing.rLeg = -20; swing.lLeg = 24; swing.y = 0.66f;

        Pose follow = swing.copy();
        follow.twist = -62; follow.rWrap = 40; follow.lWrap = -6; follow.headTurn = 40; follow.lean = 4;

        Pose ready = rest();                        // over the body
        ready.lean = 24; ready.headDown = 16; ready.rArm = 66; ready.lArm = 50; ready.rWrap = 12; ready.lWrap = 34;
        ready.wrist = -6; ready.rLeg = -16; ready.lLeg = 18; ready.y = 0.66f;

        Pose patDown = ready.copy();
        patDown.lean = 36; patDown.rArm = 46; patDown.lArm = 34; patDown.y = 0.62f;

        Pose lean = rest();                         // job done, leans on the shovel
        lean.rArm = 30; lean.wrist = -26; lean.lean = 6; lean.side = 5; lean.lArm = -4; lean.lOut = 30;
        lean.headDown = 14; lean.lLeg = 10; lean.lLegOut = 6;

        p = to(p, wind, t, 0, 18);
        p.twist += 6 * hump(t, 16, 23);
        p = to(p, swing, t, 21, 25);
        p = to(p, follow, t, 25, 33);
        p = to(p, ready, t, 50, 64);
        for (int at : PATS) p = Pose.lerp(p, patDown, ease(t, at - 5, at) - ease(t, at + 1, at + 8));
        p = to(p, lean, t, 92, 106);
        return p;
    }

    /** When the shovel pats the dirt down. */
    public static final int[] PATS = {70, 84};

    /** How high the feet still are when the mace lands. The fall itself is in the Timeline. */
    public static final float MACE_CONTACT = 0.54f;

    /** The second blow, onto them while they're down. */
    public static final int MACE_AGAIN = 58;

    private static Pose maceKiller(float t) {
        Pose air = rest();                          // already falling, mace wound back over the head
        air.lean = -20; air.rArm = 194; air.lArm = 184; air.rWrap = 12; air.lWrap = 26;
        air.wrist = 66; air.rLeg = 34; air.lLeg = -30; air.headDown = 22;

        Pose slam = rest();
        slam.lean = 30; slam.rArm = 80; slam.lArm = 72; slam.rWrap = 20; slam.lWrap = 34;
        slam.wrist = 22; slam.rLeg = 14; slam.lLeg = -22; slam.headDown = 10;

        Pose through = slam.copy();                 // follows it all the way down
        through.y = 0.5f; through.lean = 42; through.rArm = 52; through.lArm = 44; through.wrist = 12;
        through.rLeg = 44; through.lLeg = -44; through.headDown = 16;

        Pose raise = rest();                        // heaves it right back up
        raise.lean = -24; raise.rArm = 200; raise.lArm = 190; raise.rWrap = 10; raise.lWrap = 26;
        raise.wrist = 66; raise.rLeg = -22; raise.lLeg = 24; raise.y = 0.66f; raise.headDown = 24;

        Pose again = rest();                        // and brings it down with everything
        again.lean = 50; again.rArm = 66; again.lArm = 58; again.rWrap = 18; again.lWrap = 36;
        again.wrist = 4; again.rLeg = -30; again.lLeg = 40; again.y = 0.52f; again.headDown = 20;

        Pose breathe = again.copy();
        breathe.lean = 36; breathe.y = 0.58f; breathe.rArm = 50; breathe.lArm = 42; breathe.wrist = 10;

        Pose stand = rest();                        // lets the head of it hang by their boot
        stand.rArm = 18; stand.wrist = 24; stand.headDown = 26; stand.lean = 8; stand.lOut = 14; stand.rOut = 12;

        Pose p = air;
        p = to(p, slam, t, 24, 30);
        p = to(p, through, t, 31, 35);              // a beat of dead stop on contact first
        p = to(p, raise, t, 39, 52);
        p.lean -= 5 * hump(t, 49, 55);
        p = to(p, again, t, 54, MACE_AGAIN);
        p = to(p, breathe, t, 64, 74);
        p.lean += 2.5f * (float) Math.sin((t - 66) * 0.45f) * hump(t, 66, 96);
        p = to(p, stand, t, 78, 96);
        return p;
    }

    /** Driven into the floor by the blow, then jolted again where they lie. */
    private static Pose crushed(Pose before, float push, float sideways, float t, int hit) {
        float u = Math.max(0, Math.min(1, (t - hit) / 6f));
        float drop = u * u;
        float bounce = hump(t, hit + 6, hit + 13);
        float onBack = push != 0 ? push : -1;       // -1 = face up
        float slack = ease(t, hit + 1, hit + 6);

        Pose broken = new Pose();                   // limbs thrown wherever
        broken.y = 0.68f; broken.headTurn = 62; broken.headSide = 6;
        broken.rArm = onBack > 0 ? 168 : 128; broken.rOut = 38; broken.lArm = 14; broken.lOut = 72;
        broken.rLeg = -6 * onBack; broken.lLeg = 4 * onBack; broken.rLegOut = 24; broken.lLegOut = 8;
        Pose p = Pose.lerp(before, broken, slack);
        p.headDown += 38 * hump(t, hit - 1, hit + 4);                   // head takes it first
        p.y = Math.min(p.y, 0.68f - 0.16f * hump(t, hit - 1, hit + 5));

        if (sideways == 0) p.pitch = -90 * push * drop;
        else {
            p.roll = -90 * sideways * drop;
            p.turn = -90 * sideways * ease(t, hit + 4, hit + 11);
        }
        p.y += (0.14f - p.y) * drop + 0.16f * bounce;
        p.f += 0.45f * push * drop;
        p.x += 0.45f * sideways * drop;

        // limbs and body whip up off the floor, after each blow
        float jolt = hump(t, MACE_AGAIN - 1, MACE_AGAIN + 9);
        float whip = bounce + jolt;
        p.lean -= 20 * onBack * jolt;
        p.rLeg -= 34 * onBack * whip;
        p.lLeg -= 22 * onBack * whip;
        p.rOut += 16 * whip;
        p.lOut -= 20 * whip;
        p.headTurn -= 75 * ease(t, MACE_AGAIN, MACE_AGAIN + 3);
        p.y += 0.09f * jolt;
        return p;
    }

    private static Pose spearKiller(float t) {
        Pose p = rest();
        Pose aim = rest();                          // both hands, drawn back at the hip
        aim.rArm = -26; aim.wrist = 116; aim.lArm = 50; aim.lWrap = 30; aim.twist = 40; aim.lean = 8;
        aim.rLeg = -34; aim.lLeg = 30; aim.y = 0.6f; aim.headTurn = -28; aim.f = -0.12f;

        Pose lunge = rest();
        lunge.rArm = 78; lunge.wrist = 12; lunge.lArm = 62; lunge.lWrap = 26; lunge.rWrap = 12;
        lunge.twist = -10; lunge.lean = 22; lunge.f = 0.2f; lunge.rLeg = -42; lunge.lLeg = 42; lunge.y = 0.56f;

        Pose hoist = rest();                        // lifts them clean off the floor
        hoist.rArm = 100; hoist.wrist = 6; hoist.lArm = 92; hoist.lWrap = 28; hoist.rWrap = 12;
        hoist.lean = -10; hoist.y = 0.68f; hoist.f = 0.12f; hoist.rLeg = -24; hoist.lLeg = 22; hoist.headDown = -12;

        Pose drop = rest();
        drop.rArm = 44; drop.wrist = 14; drop.lArm = 30; drop.lWrap = 24; drop.lean = 22; drop.headDown = 14;
        drop.rLeg = -20; drop.lLeg = 24; drop.y = 0.64f;

        Pose after = rest();
        after.headDown = 24; after.lean = 5; after.rArm = after.lArm = 5;

        p = to(p, aim, t, 0, 18);
        p.f -= 0.05f * hump(t, 16, 24);
        p = to(p, lunge, t, 21, 27);
        p = to(p, hoist, t, 40, 52);
        p = to(p, drop, t, 58, 66);
        p = to(p, after, t, 76, 92);
        return p;
    }

    // ================================================================ victim

    /**
     * The victim always falls away from the killer: onto their back when hit from the front,
     * onto their face from behind, and over sideways (then rolling onto their back) from the side.
     */
    public static Pose victim(Weapon w, From from, float t) {
        float push = from == From.BACK ? 1 : from == From.FRONT ? -1 : 0;   // + = shoved forward
        float sideways = from == From.LEFT ? 1 : from == From.RIGHT ? -1 : 0;  // + = shoved to own right
        float toKiller = from == From.LEFT ? -1 : 1;                        // which way they look to see them
        Pose p = new Pose();
        p.rOut = p.lOut = 3;

        // ---- before the blow: they notice
        int hitAt = w == Weapon.PICKAXE ? 17 : w.impact;
        if (from == From.BACK) {
            p.headTurn = 24 * (ease(t, 2, 9) - ease(t, 14, 22));            // has no idea
        } else {
            float scared = ease(t, 6, Math.min(20, hitAt - 3));
            if (sideways != 0) p.headTurn = toKiller * 70 * scared;
            p.rArm = p.lArm = 55 * scared;
            p.rWrap = p.lWrap = 20 * scared;
            p.lean = -8 * scared;
            if (w == Weapon.AXE || w == Weapon.MACE) p.headDown = -24 * scared;   // looking up at it
        }

        // ---- the blow
        if (t > hitAt - 1) p = reaction(w, p, push, sideways, t, hitAt);

        // ---- going down
        float fall = Math.max(0, Math.min(1, (t - w.finish) / 15f));
        if (fall > 0 && w != Weapon.MACE) p = fall(p, w, push, sideways, t, fall);
        return p;
    }

    private static Pose reaction(Weapon w, Pose p, float push, float sideways, float t, int hitAt) {
        Pose hit = new Pose();
        hit.lean = -20 * push; hit.side = 18 * sideways; hit.f = 0.08f * push; hit.x = 0.08f * sideways;
        hit.headDown = -28 * push; hit.headSide = 24 * sideways;
        hit.rArm = hit.lArm = push > 0 ? -28 : 40;
        hit.rOut = hit.lOut = 32;
        hit.y = 0.68f;
        float snap = ease(t, hitAt - 1, hitAt + 3);

        Pose weak = hit.copy();                     // strength going
        weak.lean = 10 * push; weak.side = -8 * sideways; weak.headDown = 24; weak.headSide = 8 * sideways;
        weak.rArm = weak.lArm = 8; weak.rOut = weak.lOut = 9; weak.y = 0.64f; weak.rLeg = 9; weak.lLeg = -11;

        float shake = (float) Math.sin(t * 2.1);
        switch (w) {
            case SWORD -> {
                p = Pose.lerp(p, hit, snap);
                p = to(p, weak, t, 40, 62);
                p.side += 2.5f * shake * (ease(t, hitAt, hitAt + 3) - ease(t, 42, 56));
            }
            case AXE -> {                           // knees give way under the chop
                Pose buckle = hit.copy();
                buckle.lean = -6 * push; buckle.headDown = 30; buckle.y = 0.53f;
                buckle.rLeg = 44; buckle.lLeg = -40; buckle.rArm = buckle.lArm = 12; buckle.rOut = buckle.lOut = 26;
                p = Pose.lerp(p, buckle, snap);
                p = to(p, weak, t, 50, 58);         // hauled half up as it comes out
                p.side += 2.5f * shake * (ease(t, hitAt, hitAt + 3) - ease(t, 40, 50));
            }
            case PICKAXE -> {                       // a flinch per tap, each worse than the last
                Pose flinch = hit.copy();
                flinch.lean *= 0.6f; flinch.side *= 0.6f; flinch.headDown *= 0.6f;
                Pose dazed = weak.copy();
                dazed.headSide = 14; dazed.side += 5;
                p = Pose.lerp(p, flinch, snap);
                p = to(p, dazed, t, 21, 28);
                p = to(p, hit, t, 30, 34);
                p = to(p, weak, t, 35, 45);
                Pose crack = hit.copy();
                crack.y = 0.6f; crack.headDown = 20; crack.lean = -26 * push; crack.side = 26 * sideways;
                p = to(p, crack, t, 46, 51);
            }
            case SHOVEL -> {                        // whacked round the head
                Pose bonk = hit.copy();
                float away = sideways != 0 ? sideways : 1;
                bonk.headSide = 48 * away; bonk.headTurn = 60 * away; bonk.side = 22 * away; bonk.lean = -14 * push;
                bonk.rArm = bonk.lArm = 20; bonk.rOut = bonk.lOut = 55; bonk.twist = 35 * away;
                p = Pose.lerp(p, bonk, snap);
            }
            case MACE -> p = crushed(p, push, sideways, t, hitAt);
            case SPEAR -> {                         // hanging off the point
                p = Pose.lerp(p, hit, snap);
                Pose hang = hit.copy();
                hang.lean = 14; hang.headDown = 30; hang.side = 0; hang.rArm = hang.lArm = 6;
                hang.rOut = hang.lOut = 14; hang.rLeg = 22; hang.lLeg = -6;
                p = to(p, hang, t, 40, 52);
                float kick = hump(t, 42, 62) * (float) Math.sin(t * 0.9f);
                p.rLeg += 16 * kick; p.lLeg -= 16 * kick;
            }
        }
        return p;
    }

    private static Pose fall(Pose p, Weapon w, float push, float sideways, float t, float fall) {
        float drop = fall * fall;                   // gravity: slow, then fast
        float shove = 1 - (1 - fall) * (1 - fall);
        float bounce = hump(t, w.finish + 15, w.finish + 23);
        float standing = p.y;

        Pose down = p.copy();                       // limbs go slack
        down.lean = 0; down.side = 0; down.twist = 0; down.headDown = 0; down.headSide = 0; down.headTurn = 55;
        down.rArm = push > 0 ? 150 : 20; down.rOut = push > 0 ? 30 : 55; down.lArm = 8; down.lOut = 36;
        down.rDrop = down.lDrop = 0;
        down.rLeg = 0; down.lLeg = 0; down.rLegOut = 9; down.lLegOut = 14;
        p = Pose.lerp(p, down, ease(t, w.finish + 5, w.finish + 22));

        if (sideways == 0) {
            p.pitch = -90 * push * drop + 5 * push * bounce;
            p.y = standing + (0.14f - standing) * drop + 0.07f * bounce;
            p.f += 0.65f * push * shove;
        } else {                                    // over on their side, then roll onto their back
            // with a weapon still in them they stay on their side, so it points up instead of into the floor
            float roll = w.stays() ? 0 : ease(t, w.finish + 14, w.finish + 24);
            p.roll = -90 * sideways * drop + 5 * sideways * bounce;
            p.turn = -90 * sideways * roll;
            float lying = 0.31f + (0.14f - 0.31f) * roll;
            p.y = standing + (lying - standing) * drop + 0.06f * bounce;
            p.x += 0.65f * sideways * shove;
            if (w.stays()) {                        // curled on their side, nothing poking into the floor
                Pose curled = p.copy();
                curled.rArm = 35; curled.lArm = 68; curled.rOut = curled.lOut = 1;
                curled.rLeg = 26; curled.lLeg = -8; curled.rLegOut = curled.lLegOut = 0; curled.headTurn = 0;
                p = Pose.lerp(p, curled, ease(t, w.finish + 6, w.finish + 20));
            }
        }
        return p;
    }
}
