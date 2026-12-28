package me.snuggle;

/**
 * All choreography, built from a few clean poses with smooth blends between them.
 * t is in ticks. "s" is +1 when the partner is on this puppet's right, -1 on its left.
 */
public final class Anims {
    public static final int KISS_TICKS = 120;
    public static final int KISS_MOMENT = 50;
    public static final int DEEP_TICKS = 170;
    public static final int DEEP_MOMENT = 66;
    public static final String[] CUDDLES = {"lean", "nuzzle", "smooch", "sleepy"};

    private static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * t * (t * (t * 6 - 15) + 10);     // soft start and soft stop
    }

    /** 0 -> 1 -> 0 hump, used for wind-ups before a move. */
    private static float bump(float t, float from, float to) {
        return t <= from || t >= to ? 0 : (float) Math.sin((t - from) / (to - from) * Math.PI);
    }

    private static float span(float t, float from, float to) { return ease((t - from) / (to - from)); }

    private static float wave(float t, float period) { return (float) Math.sin(t / period * Math.PI * 2); }

    /** Tiny drifting motion on head and arms. The periods don't line up, so the loop never shows. */
    private static void life(Pose p, float t, int actor, float amount) {
        p.headSide += amount * (1.3f * wave(t + actor * 41, 137) + 0.7f * wave(t + actor * 29, 211));
        p.headDown += amount * 0.9f * wave(t + actor * 13, 173);
        p.rArm += amount * 0.8f * wave(t + actor * 7, 97);
        p.lArm += amount * 0.8f * wave(t + actor * 7 + 31, 113);
    }

    /** A slow, affectionate squeeze every few seconds: 0 -> 1 -> 0. */
    private static float squeeze(float t) {
        if (t < 50) return 0;
        float c = (t - 50) % 130;
        return span(c, 0, 16) - span(c, 24, 50);
    }

    private static Pose stand() {
        Pose p = new Pose();
        p.rOut = p.lOut = 2;
        return p;
    }

    private static final float LEG = 0.7f;      // hip to sole

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    /** How long it takes to cover `dist` blocks at an easy walking pace. */
    private static float walkTicks(float dist) {
        return Math.abs(dist) < 0.05f ? 1 : clamp(Math.abs(dist) / 0.05f, 14, 28);
    }

    /**
     * Walks from where the player stands (t = 0) to the meeting spot, and back again from `leave`.
     * The leg swing is driven by distance covered, not by the clock.
     */
    private static void walk(Pose p, float t, float walk, float leave) {
        float ticks = walkTicks(walk);
        float in = ease(t / ticks) * 0.5f + clamp(t / ticks, 0, 1) * 0.5f;
        float outT = (t - leave) / Math.min(ticks, 23);
        float out = ease(outT) * 0.5f + clamp(outT, 0, 1) * 0.5f;
        float hips = (in - out) * walk;
        p.f += hips;
        if (Math.abs(walk) < 0.05f) return;

        int n = Math.max(1, (int) Math.ceil(Math.abs(walk) / 0.7f));
        float stride = walk / n;
        float done = clamp(hips / stride, 0, n);            // distance covered, in strides
        // legs follow the distance walked on a single smooth curve, so there are no sudden reversals
        float most = (float) Math.asin(clamp(stride / (2 * LEG), -0.5f, 0.5f));
        float leg = most * (float) Math.sin(done * Math.PI);
        float deg = (float) Math.toDegrees(leg);
        p.rLeg += deg; p.lLeg -= deg;
        p.rArm -= deg * 0.6f; p.lArm += deg * 0.6f;
        p.y -= LEG * (1 - (float) Math.cos(leg));
        // the body walks too: lean into it, shoulders counter the hips, weight rocks side to side
        float going = (float) Math.sin(clamp(hips / walk, 0, 1) * Math.PI);
        p.lean += 4 * going * Math.signum(walk);
        p.twist += deg * 0.2f;
        p.side += deg * 0.08f;
        p.headTurn -= deg * 0.12f;                          // eyes stay on the other person
    }

    // ---------------------------------------------------------------- standing kisses

    /** actor 0 starts the kiss, actor 1 receives it. Each starts `walk` blocks from its kissing spot. */
    public static Pose kiss(int actor, float t, float walk) {
        Pose p = stand();

        Pose hold = stand();
        hold.lean = 10;
        if (actor == 0) {                       // hands at their sides
            hold.rArm = hold.lArm = 55;
            hold.headSide = 14;
        } else {                                // arms up round them, one foot back
            hold.rArm = hold.lArm = 100;
            hold.rOut = hold.lOut = 6;
            hold.rWrap = hold.lWrap = 26; hold.rSpread = hold.lSpread = 0.08f;
            hold.headSide = 14; hold.headDown = -5;
            hold.lLeg = -40 * (span(t, 44, 56) - span(t, 72, 82));
        }
        p = Pose.lerp(p, hold, span(t, 30, 48) - span(t, 74, 90));
        float wind = bump(t, 22, 36);
        p.lean -= 4 * wind; p.headDown += (actor == 0 ? -4 : 5) * wind;
        p.headSide += 6 * bump(t, 24, 50);                  // the head tilts before the body arrives
        p.lArm *= 1 - 0.06f * bump(t, 30, 60);              // hands don't move as a matched pair
        float shy = span(t, 74, 84) - span(t, 92, 104);     // bashful little look down after
        p.headDown += (actor == 0 ? 7 : 11) * shy;
        p.headSide += (actor == 0 ? -5 : 8) * shy;
        life(p, t, actor, 0.6f);
        walk(p, t, walk, 92);
        return p;
    }

    /** The dip: actor 0 goes in deep, actor 1 is tipped back in their arms. */
    public static Pose deepKiss(int actor, float t, float walk) {
        Pose p = stand();

        Pose close = stand();                   // a soft first kiss
        close.lean = 9;
        close.headSide = 14;
        close.rArm = close.lArm = actor == 0 ? 82 : 108;
        close.rWrap = close.lWrap = 26;
        close.rSpread = close.lSpread = 0.08f;

        Pose dip = stand();
        dip.headSide = 18;
        dip.rSpread = dip.lSpread = 0.08f;
        if (actor == 0) {
            dip.lean = 38; dip.f = 0.19f; dip.headDown = 4;
            dip.rArm = 96; dip.rDrop = 0.08f; dip.rWrap = 18; dip.rOut = -6;    // under their back
            dip.lArm = 120; dip.lWrap = 22;                     // up by their neck
            dip.rLeg = 32; dip.lLeg = -28;                      // lunge
            dip.y = 0.62f;
        } else {
            dip.lean = -30; dip.headDown = -6;
            dip.rArm = dip.lArm = 98; dip.rOut = dip.lOut = 5;
            dip.rWrap = dip.lWrap = 20;  // round their neck
            dip.rLeg = 48;                                      // foot off the floor
            dip.lLeg = -6;
        }

        p = Pose.lerp(p, close, span(t, 28, 42) - span(t, 126, 140));
        p.lean -= 4 * bump(t, 20, 34);                      // small breath before the first kiss
        p.lean -= 3 * bump(t, 44, 54);                      // wind up before the dip
        p = Pose.lerp(p, dip, span(t, 48, 68) - span(t, 108, 126));
        // one slow extra press at the bottom of the dip
        float press = span(t, 76, 88) - span(t, 92, 104);
        if (actor == 0) p.lean += 4 * press; else p.lean -= 3 * press;
        float shy = span(t, 128, 138) - span(t, 142, 156);
        p.headDown += 9 * shy; p.headSide += (actor == 0 ? -6 : 8) * shy;
        life(p, t, actor, 0.4f);
        walk(p, t, walk, 142);
        return p;
    }

    // ---------------------------------------------------------------- sofa

    public static Pose sit(float t, int actor) {
        Pose p = new Pose();
        p.y = 0.62f; p.f = 0.12f;
        p.rLeg = p.lLeg = 90; p.rLegOut = p.lLegOut = 3;
        p.rArm = p.lArm = 32;
        p.lean = -3 + wave(t + actor * 17, 80);        // breathing
        return p;
    }

    /** Actor 0 wraps an arm round, actor 1 leans in. */
    public static Pose sofa(String style, int actor, int s, float t) {
        Pose p = sit(t, actor);
        boolean holder = actor == 0;
        float slow = wave(t, 90);
        float nearArm, nearOut, nearBack = 0, nearDrop = 0;
        if (holder) {                                   // arm behind their back
            nearArm = 0; nearOut = 72; nearBack = 0.2f; nearDrop = 0.12f;
            p.headSide = 7 * s;
        } else {                                        // head on their shoulder
            nearArm = 40; nearOut = -4;
            p.side = 8 * s; p.headSide = 13 * s;
        }
        switch (style) {
            case "nuzzle" -> {
                float rub = wave(t, 40);
                p.headTurn = s * (24 + 9 * rub);
                p.headSide = s * (9 + 5 * rub);
            }
            case "smooch" -> {
                float k = span(t % 90, 8, 28) - span(t % 90, 56, 76);
                p.twist = s * 22 * k;
                p.headTurn = s * 50 * k;
                p.headSide *= 1 - k;
                p.side += s * 5 * k;
            }
            case "deep" -> {                            // one leans right over, the other sinks back
                float k = span(t, 8, 34) - span(t, 96, 120);
                if (holder) {
                    p.twist = s * 30 * k; p.side = s * 25 * k; p.lean += 2 * k;
                    p.headTurn = s * 34 * k; p.headSide = 7 * s * (1 - k) - s * 12 * k; p.headDown = 8 * k;
                    nearArm = 45 * k; nearOut -= 40 * k; nearBack *= 1 - k;
                } else {
                    p.twist = s * 38 * k; p.side = 8 * s * (1 - k) - s * 3 * k; p.lean -= 10 * k;
                    p.headTurn = s * 38 * k; p.headSide = 13 * s * (1 - k) - s * 12 * k; p.headDown = -8 * k;
                    nearArm = 40 + 55 * k;
                }
            }
            case "sleepy" -> {
                p.headDown = 17 + 3 * slow;
                p.headSide = s * (holder ? 12 : 19);
            }
            default -> p.headSide += s * slow * 2;
        }
        if (!style.equals("deep")) {
            life(p, t, actor, 1);
            float hold = squeeze(t);
            if (holder) { nearOut -= 4 * hold; p.headDown += 4 * hold; }
            else { p.side += s * 3 * hold; p.headSide += s * 4 * hold; p.headDown += 3 * hold; }
        }
        if (s > 0) { p.rArm = nearArm; p.rOut = nearOut; p.rBack = nearBack; p.rDrop = nearDrop; }
        else       { p.lArm = nearArm; p.lOut = nearOut; p.lBack = nearBack; p.lDrop = nearDrop; }
        return p;
    }

    // ---------------------------------------------------------------- standing hug

    public static final int HUG_LEAVE_TICKS = 28;

    /** `leave` is the tick they start letting go. */
    public static Pose hug(int actor, float t, float walk, float leave) {
        Pose p = stand();
        Pose held = stand();
        held.lean = 5;
        held.side = wave(t, 70) * 4 * (actor == 0 ? 1 : -1);
        held.headSide = 22; held.headDown = 6;
        held.rArm = held.lArm = actor == 0 ? 72 : 102;
        held.rOut = held.lOut = actor == 0 ? 1 : 4;
        held.rWrap = held.lWrap = actor == 0 ? 33 : 39;
        held.rSpread = held.lSpread = 0.09f;    // hands meet behind the other's back
        float arms = span(t, walkTicks(walk) - 6, walkTicks(walk) + 8) - span(t, leave, leave + 13);
        p = Pose.lerp(p, held, Math.max(0, arms));
        float late = Math.max(0, span(t, walkTicks(walk) - 2, walkTicks(walk) + 13) - span(t, leave + 3, leave + 17));
        p.lArm = held.lArm * late; p.lWrap = held.lWrap * late;      // second arm closes a beat later
        float hold = squeeze(t) * late;
        p.rWrap += 3 * hold; p.lWrap += 3 * hold; p.lean += 2.5f * hold;
        p.headDown += 4 * hold; p.headSide += 4 * hold;
        p.headTurn += 3 * wave(t, 46) * hold;                        // little nuzzle
        life(p, t, actor, 0.8f * late);
        float open = bump(t, walkTicks(walk) - 12, walkTicks(walk) + 8);
        p.rOut += 32 * open; p.lOut += 32 * open;
        p.rArm += 18 * open; p.lArm += 18 * open;
        p.lean -= 4 * open;
        walk(p, t, walk, leave + 4);
        return p;
    }

    // ---------------------------------------------------------------- dap up

    public static final int DAP_TICKS = 92;
    public static final int DAP_MOMENT = 38;

    /** Walk up, swing the right hands together, pull in for a back pat, step off. */
    public static Pose dap(int actor, float t, float walk, boolean big) {
        Pose p = stand();

        Pose raise = stand();
        raise.rArm = 145; raise.rOut = 18; raise.twist = 18;
        if (big) {                              // the huge wind-up
            raise.rArm = 195; raise.rOut = 35; raise.twist = 48; raise.lean = -16;
            raise.lArm = 60; raise.lOut = 30; raise.headDown = -10;
        }

        Pose clasp = stand();
        clasp.rArm = 72; clasp.rWrap = 30; clasp.lean = 6; clasp.twist = -8;
        if (big) { clasp.lean = 16; clasp.twist = -20; clasp.lArm = -35; clasp.lOut = 25; }

        Pose pull = stand();
        pull.lean = 9; pull.headSide = 16;
        pull.rArm = 48; pull.rWrap = 40;
        pull.lArm = 96; pull.lWrap = 36; pull.lSpread = 0.09f;
        pull.rLeg = 14; pull.lLeg = -14; pull.y = 0.68f;

        float wind = bump(t, big ? 10 : 18, big ? 26 : 32);
        p.rArm -= 22 * wind; p.lean += 4 * wind; p.twist -= 8 * wind;
        p = Pose.lerp(p, raise, span(t, big ? 18 : 26, 33));
        p = Pose.lerp(p, clasp, span(t, big ? 35 : 33, DAP_MOMENT));
        float in = span(t, 44, 52) - span(t, 66, 74);
        p = Pose.lerp(p, pull, in);
        p = Pose.lerp(p, stand(), span(t, 66, 76));
        p.f += 0.33f * in;
        if (t > 52 && t < 66) p.lArm += 9 * wave(t - 52, 7);     // two pats
        walk(p, t, walk, 68);
        return p;
    }

    // ---------------------------------------------------------------- petting

    public static final int PET_LEAVE_TICKS = 32;

    /** Actor 0 walks up and strokes actor 1's head. */
    public static Pose pet(int actor, float t, float walk, float leave) {
        Pose p = stand();
        Pose held = stand();
        float k = Math.max(0, span(t, 28, 40) - span(t, leave, leave + 15));
        float stroke = wave(t, 18);
        if (actor == 0) {
            held.lean = 5; held.headDown = 8;
            held.rArm = 134 + 8 * stroke; held.rWrap = 22 + 5 * stroke; held.rSpread = 0.04f;
        } else {                                        // leans into the hand
            held.headDown = 12; held.headSide = 9 + 6 * stroke; held.side = 3 * stroke;
            held.lean = 3;
        }
        p = Pose.lerp(p, held, k);
        if (actor == 0) { p.rOut += 16 * bump(t, 26, 42); p.lean -= 3 * bump(t, 22, 34); }
        else {
            p.headDown -= 6 * bump(t, 24, 38);              // peeks up at the hand first
            float happy = squeeze(t) * k;                   // presses up into the hand with a wiggle
            p.headDown -= 5 * happy; p.headSide += 6 * wave(t, 14) * happy; p.side += 2 * wave(t, 14) * happy;
        }
        life(p, t, actor, 0.7f * k);
        walk(p, t, walk, leave + 6);
        return p;
    }

    /** Actor 0 sits and holds; actor 1 lies on their back with their head in actor 0's lap. */
    public static Pose lap(int actor, int s, float t) {
        float breathe = wave(t + actor * 20, 80);
        float stroke = wave(t, 24);
        if (actor == 0) {
            Pose p = sit(t, actor);
            p.lean = 6 + 0.5f * breathe;
            p.headDown = 30; p.headTurn = 6 * s;
            float pet = 68 + 5 * stroke, petIn = 28 + 9 * stroke;   // far hand strokes their hair
            if (s > 0) {                                             // near hand rests on their chest
                p.rArm = 46; p.rOut = 10; p.rSpread = 0.06f;
                p.lArm = pet; p.lWrap = petIn;
            } else {
                p.lArm = 46; p.lOut = 10; p.lSpread = 0.06f;
                p.rArm = pet; p.rWrap = petIn;
            }
            life(p, t, actor, 0.7f);
            return p;
        }
        Pose p = new Pose();
        p.pitch = 90; p.y = 0.76f;
        p.lean = 4 + 0.5f * breathe;                    // lying nearly flat
        p.headTurn = 14 * s; p.headDown = 8;            // just a small look up at whoever is holding them
        p.headSide = 2 * stroke * s;
        p.rArm = p.lArm = 14; p.rWrap = p.lWrap = 16;   // hands on their tummy
        p.rLeg = -8; p.lLeg = -7;
        life(p, t, actor, 0.5f);
        p.headDown -= 4 * squeeze(t);                   // tips their head up into the strokes
        return p;
    }

    // ---------------------------------------------------------------- bed

    /** Actor 0 lies on their back, actor 1 lies on top of them, sleepy. */
    public static Pose bed(int actor, int s, float t) {
        Pose p = new Pose();
        float breathe = wave(t, 90);                    // shared, so the bodies rise together
        p.y = 0;
        if (actor == 0) {                               // on their back, arms wrapped round
            p.pitch = 90;
            p.rSpread = p.lSpread = 0.08f;
            p.headDown = 6; p.headSide = 6 * s;
            p.rArm = 22; p.rOut = -24; p.rBack = -0.1f;
            p.lArm = 19; p.lOut = -10; p.lBack = -0.1f; p.lDrop = 0.16f;
            p.rLegOut = p.lLegOut = 3;
            float hold = squeeze(t);                    // sleepy squeeze and a slow back stroke
            p.rArm += 3 * hold; p.rOut -= 3 * hold; p.headDown += 3 * hold;
            p.lArm += 2.5f * wave(t, 64) * hold;
            p.headSide += 1.5f * s * wave(t, 157);
        } else {                                        // face down on their chest (yaw is turned round)
            p.pitch = -90;
            p.y = 0.16f + 0.008f * breathe;
            p.f = -0.48f;
            p.lean = -6 - breathe;                      // bodies sink into each other a little
            p.headTurn = 80 * s + 2 * wave(t, 130);     // cheek down
            p.rArm = p.lArm = 8;
            p.rOut = p.lOut = 24;
            p.rSpread = p.lSpread = 0.06f;
            p.rLeg = p.lLeg = 4;                    // tipped down to rest on their legs
            p.rBack = p.lBack = -0.11f;             // limbs rest down on them; head and torso stay put
            p.legBack = -0.09f;
            p.rLegOut = 2; p.lLegOut = 9;
            float nuzzle = squeeze(t + 65);             // answers between the other one's squeezes
            p.headTurn += 4 * s * wave(t, 34) * nuzzle;
            p.rArm += 3 * nuzzle;
        }
        return p;
    }

    /**
     * Someone from a neighbouring bed: rolls onto their side, scoots over and drapes an arm and leg across.
     * toward = +1 if the couple is on their right, -1 if on their left.
     */
    public static Pose bedJoin(int toward, float shift, float t, float since) {
        Pose from = new Pose();                         // lying on their back in their own bed
        from.y = 0;
        from.pitch = 90;

        Pose p = from.copy();
        float breathe = wave(t, 90);
        p.x = shift * toward;
        p.y = 0.12f + 0.008f * breathe;
        p.roll = -78 * toward;                          // onto their side, facing the others
        p.lean = -5 - breathe;
        p.headDown = 10;
        boolean leftOnTop = toward > 0;
        float over = 70 + 2 * wave(t, 130), under = 15;
        p.lArm = leftOnTop ? over : under;
        p.rArm = leftOnTop ? under : over;
        p.lLeg = leftOnTop ? 22 : 6;
        p.rLeg = leftOnTop ? 6 : 22;

        life(p, t, 2 + (toward > 0 ? 0 : 1), 0.8f);
        float hold = squeeze(t + 30);
        p.lean -= 2 * hold; p.headDown += 4 * hold;

        Pose out = Pose.lerp(from, p, span(since, 0, 34));
        float armIn = span(since, 14, 46);              // the arm comes over once they've rolled
        float lift = 14 * bump(since, 14, 46);
        if (leftOnTop) out.lArm = p.lArm * armIn + lift; else out.rArm = p.rArm * armIn + lift;
        out.headDown = p.headDown * span(since, 24, 54);    // head settles last
        return out;
    }

    // ---------------------------------------------------------------- against the wall

    public static Pose wallSitter(int side, boolean shoulderTaken, float t) {
        Pose p = new Pose();
        p.y = 0;
        p.rLeg = p.lLeg = 88; p.rLegOut = p.lLegOut = 4;
        p.lean = -10 + 0.8f * wave(t, 90);
        p.headDown = 16 + 3 * wave(t, 160);             // dozing off
        p.headSide = shoulderTaken ? -9 * side : 4 * side;
        float stroke = wave(t, 48);
        float lapArm = 60 + 5 * stroke, lapWrap = 16 + 8 * stroke;      // slow hair strokes
        float nearArm = shoulderTaken ? 0 : 38, nearOut = shoulderTaken ? 72 : 0;
        float back = shoulderTaken ? 0.14f : 0, drop = shoulderTaken ? 0.12f : 0;
        float nearWrap = shoulderTaken ? 0 : 24;
        if (side > 0) {
            p.rArm = lapArm; p.rWrap = lapWrap;
            p.lArm = nearArm; p.lOut = nearOut; p.lBack = back; p.lDrop = drop; p.lWrap = nearWrap;
        } else {
            p.lArm = lapArm; p.lWrap = lapWrap;
            p.rArm = nearArm; p.rOut = nearOut; p.rBack = back; p.rDrop = drop; p.rWrap = nearWrap;
        }
        life(p, t, 0, 0.5f);
        return p;
    }

    public static Pose wallLap(int side, float t) {
        Pose p = new Pose();
        p.pitch = 81; p.y = 0.02f;                      // head end raised onto the lap
        p.lean = 3 + 0.6f * wave(t + 20, 80);
        p.headTurn = 16 * side; p.headDown = 8;
        p.rArm = p.lArm = 14; p.rWrap = p.lWrap = 16;
        p.rLeg = 9; p.lLeg = 11;
        life(p, t, 1, 0.6f);
        return p;
    }

    public static Pose wallShoulder(int side, float t) {
        Pose p = new Pose();
        p.y = 0;
        p.rLeg = p.lLeg = 87; p.rLegOut = 3; p.lLegOut = 7;
        p.lean = -9 + 0.8f * wave(t + 45, 90);
        p.side = 13 * side; p.headSide = 15 * side; p.headDown = 17;
        p.rArm = p.lArm = 30; p.rWrap = p.lWrap = 16;
        life(p, t, 2, 0.5f);
        return p;
    }

    /** Lying on their back beside the group, head tipped in, one arm hugging across. */
    public static Pose bedSide(int toward, float t, int column) {
        Pose p = new Pose();
        p.y = 0; p.pitch = 90;
        p.headSide = 15 * toward; p.headTurn = 24 * toward; p.headDown = 7;
        float breathe = wave(t + column * 31, 90);
        float over = (column == 1 ? 40 : 27) + 1.5f * breathe;     // the couple is taller than one person
        float out = 50 + 2 * wave(t + column * 17, 150);           // slow rubbing
        if (toward > 0) { p.rArm = over; p.rOut = out; p.lArm = 5; p.lOut = 6; p.lLeg = 7; }
        else { p.lArm = over; p.lOut = out; p.rArm = 5; p.rOut = 6; p.rLeg = 7; }
        p.rLegOut = p.lLegOut = 3;
        life(p, t, 2 + column, 0.6f);
        return p;
    }

    // ---------------------------------------------------------------- piggyback

    public static final int CLIMB_TICKS = 30;

    /** The rider, placed around the carrier's feet: a hop up from behind, then a sleepy cling. */
    public static Pose piggyback(float t) {
        Pose ride = new Pose();
        float breathe = wave(t, 84);
        ride.f = -0.38f; ride.x = 0.23f; ride.y = 0.78f + 0.008f * breathe;
        ride.lean = 9 + 0.8f * breathe;
        ride.rArm = 82; ride.lArm = 76; ride.rWrap = 14; ride.lWrap = 24;      // round their shoulders
        ride.rSpread = ride.lSpread = 0.07f;
        ride.rLeg = 68; ride.lLeg = 64; ride.rLegOut = ride.lLegOut = 24;     // round their waist
        float dozing = span(t, 300, 380);                                   // gets sleepier if left alone
        ride.headSide = -9 - 5 * dozing; ride.headDown = 9 + 8 * dozing;
        float nuzzle = squeeze(t);
        ride.headTurn = -8 + 7 * wave(t, 30) * nuzzle;
        ride.lean += 2 * nuzzle;
        life(ride, t, 1, 0.8f);
        if (t >= CLIMB_TICKS) return ride;

        Pose behind = new Pose();
        behind.f = -0.75f; behind.x = 0.1f;
        Pose out = Pose.lerp(behind, ride, span(t, 8, CLIMB_TICKS - 2));
        float crouch = bump(t, 0, 11);
        out.y -= 0.14f * crouch;
        out.lean += 18 * crouch;
        out.y += 0.24f * bump(t, 9, CLIMB_TICKS);                           // the hop
        float reach = span(t, 3, 16);
        out.rArm = ride.rArm * reach + 25 * bump(t, 8, 22);
        out.lArm = ride.lArm * reach + 25 * bump(t, 10, 24);
        float legs = span(t, 15, CLIMB_TICKS);                              // legs wrap last
        out.rLeg = ride.rLeg * legs; out.lLeg = ride.lLeg * legs;
        out.rLegOut = ride.rLegOut * legs; out.lLegOut = ride.lLegOut * legs;
        return out;
    }
}
