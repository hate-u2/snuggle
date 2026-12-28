package me.snuggle;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import java.util.*;
import me.snuggle.FinisherAnims.From;
import me.snuggle.FinisherAnims.Weapon;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Turns a lethal weapon hit between players into a short cutscene, then leaves the body behind. */
final class Finisher implements Listener {
    private final Snuggle plugin;
    private final NamespacedKey savedKey;
    private final Map<UUID, Cut> busy = new HashMap<>();
    private final Set<Cut> cuts = new LinkedHashSet<>();
    private final Set<Entity> leftovers = new HashSet<>();
    private final Set<UUID> dying = new HashSet<>();

    private static final class Cut {
        Player killer, victim;
        boolean over;
        int age;                 // frame of the plan being shown
        int ticks, freeze;       // real ticks so far, and ticks left of the little pause on a hit
        float clock;             // age before rounding
        Weapon style;
        From from;
        Timeline plan;
        Vector3f base, axis, right;
        float yaw, side = 1;                 // side: which side of the action the camera is on
        Puppet killerPuppet, victimPuppet;
        ItemDisplay held, camera;
        ItemStack weapon;
        Location killerWas, victimWas;
    }

    Finisher(Snuggle plugin) {
        this.plugin = plugin;
        this.savedKey = new NamespacedKey(plugin, "cinema");
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    boolean busy(Player p) { return busy.containsKey(p.getUniqueId()); }

    // ------------------------------------------------------------ trigger

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethalHit(EntityDamageByEntityEvent e) {
        if (!plugin.getConfig().getBoolean("kill-animations", true)
                || !(e.getEntity() instanceof Player v) || !(e.getDamager() instanceof Player k)
                || !melee(e)
                || dying.contains(v.getUniqueId()) || busy(v) || busy(k)
                || e.getFinalDamage() < v.getHealth()) return;
        ItemStack weapon = k.getInventory().getItemInMainHand();
        Weapon style = styleOf(weapon.getType());
        if (style == null || hasTotem(v) || !free(v) || !free(k) || !v.getWorld().equals(k.getWorld())) return;

        // hits often land mid-jump or mid-knockback, so stage it on the floor underneath
        Location kl = k.getLocation(), vl = v.getLocation();
        Location ground = floor(vl);
        if (ground == null) return;
        Vector3f base = ground.toVector().toVector3f();
        Vector3f line = vl.toVector().toVector3f().sub(kl.toVector().toVector3f());
        line.y = 0;
        double body = Math.toRadians(v.getBodyYaw());
        Vector3f facing = new Vector3f((float) -Math.sin(body), 0, (float) Math.cos(body));
        if (line.lengthSquared() < 0.01f) line.set(facing);
        line.normalize();
        Vector3f axis = findRoom(v.getWorld(), base, line);
        if (axis == null) return;

        e.setCancelled(true);
        Cut c = new Cut();
        c.killer = k;
        c.victim = v;
        c.style = style;
        c.weapon = weapon.clone();
        c.base = base;
        c.axis = axis;
        c.right = new Vector3f(-axis.z, 0, axis.x);
        c.yaw = (float) Math.toDegrees(Math.atan2(-axis.x, axis.z));
        float dot = facing.dot(axis);
        if (dot > 0.7f) c.from = From.BACK;                  // facing away from the killer
        else if (dot < -0.7f) c.from = From.FRONT;
        else c.from = new Vector3f(-facing.z, 0, facing.x).dot(axis) < 0 ? From.RIGHT : From.LEFT;
        busy.put(v.getUniqueId(), c);
        busy.put(k.getUniqueId(), c);
        cuts.add(c);
        Bukkit.getScheduler().runTask(plugin, () -> begin(c));
    }

    /** Normal hits, sweeps, mace smashes and spear hits. Not thorns, arrows and so on. */
    private static boolean melee(EntityDamageByEntityEvent e) {
        DamageType type = e.getDamageSource().getDamageType();
        return type == DamageType.PLAYER_ATTACK || type == DamageType.MACE_SMASH || type == DamageType.SPEAR;
    }

    private static Weapon styleOf(Material m) {
        String n = m.name();
        if (n.equals("MACE")) return Weapon.MACE;
        for (Weapon w : Weapon.values())
            if (n.endsWith("_" + w.name())) return w;
        return null;
    }

    /** The floor under a spot, or null if it is a long way down. */
    private static Location floor(Location l) {
        RayTraceResult hit = l.getWorld().rayTraceBlocks(l.clone().add(0, 0.2, 0), new Vector(0, -1, 0), 7,
                FluidCollisionMode.NEVER, true);
        if (hit == null) return null;
        Location out = l.clone();
        out.setY(hit.getHitPosition().getY());
        return out;
    }

    /** The line the blow travels along: the real one if there's space, otherwise the nearest that has it. */
    private static Vector3f findRoom(World w, Vector3f base, Vector3f line) {
        for (float fall : new float[]{1.6f, 0.8f})
            for (int turn : new int[]{0, 45, -45, 90, -90, 135, -135, 180}) {
                Vector3f axis = new Vector3f(line).rotateY((float) Math.toRadians(turn));
                boolean ok = true;
                for (float d : new float[]{-1.3f, -0.65f, 0.8f, fall})
                    ok &= standable(w, new Vector3f(axis).mul(d).add(base));
                if (ok) return axis;
            }
        return null;
    }

    private static boolean hasTotem(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    private static boolean free(Player p) {
        return !p.isDead() && !p.isInsideVehicle() && !p.isSwimming() && !p.isGliding() && !p.isSleeping()
                && !p.isInvisible() && p.getGameMode() != GameMode.SPECTATOR;
    }

    private static boolean standable(World w, Vector3f at) {
        Location l = new Location(w, at.x, at.y, at.z);
        return l.clone().add(0, 0.6, 0).getBlock().isPassable() && l.clone().add(0, 1.4, 0).getBlock().isPassable()
                && (!l.clone().add(0, -0.1, 0).getBlock().isPassable() || !l.clone().add(0, -0.6, 0).getBlock().isPassable());
    }

    // ------------------------------------------------------------ cutscene

    private Location loc(Cut c, float right, float up, float along) {
        Vector3f v = new Vector3f(c.base).add(new Vector3f(c.right).mul(right)).add(new Vector3f(c.axis).mul(along));
        return new Location(c.victimWas.getWorld(), v.x, v.y + up, v.z);
    }

    private void begin(Cut c) {
        if (c.over) return;
        if (!c.killer.isOnline() || !c.victim.isOnline()) { finish(c, true); return; }
        plugin.release(c.killer);
        plugin.release(c.victim);
        c.killerWas = c.killer.getLocation();
        c.victimWas = c.victim.getLocation();

        Quaternionf toStage = new Quaternionf().rotationY((float) Math.toRadians(c.yaw));
        Vector3f start = toStage.transform(c.killerWas.toVector().toVector3f().sub(c.base));
        start.y = Math.max(-1, Math.min(4, start.y));
        if (c.style == Weapon.MACE) {               // drop from at least 3.8 up, unless there's a ceiling
            Location ground = new Location(c.victimWas.getWorld(), c.base.x, c.base.y, c.base.z);
            start.y = Math.min(headroom(ground), Math.max(3.8f, Math.min(5, start.y)));
        }
        float height = Math.max(0, (float) c.victimWas.getY() - c.base.y);
        c.plan = new Timeline(c.style, c.from, start, c.killer.getLocation().getYaw() - c.yaw,
                c.victim.getBodyYaw() - c.yaw, height);

        // film from whichever side has the open view
        if (room(c, -1) > room(c, 1)) c.side = -1;

        Location anchor = loc(c, 0, 1.2f, 0);
        c.killerPuppet = new Puppet(plugin, c.killer, anchor, false);
        c.victimPuppet = new Puppet(plugin, c.victim, anchor, false);
        Location at = anchor.clone();
        at.setYaw(0);
        at.setPitch(0);
        c.held = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setItemStack(c.weapon);
            d.setViewRange(0.6f);
            // spears have a different model in the hand; this asks for the flat one like other tools
            if (c.style == Weapon.SPEAR) d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        });
        c.camera = at.getWorld().spawn(shot(c, 0), ItemDisplay.class, d -> d.setPersistent(false));
        render(c);
        for (Player p : new Player[]{c.killer, c.victim}) {
            Location l = p.getLocation();
            p.getPersistentDataContainer().set(savedKey, PersistentDataType.STRING, p.getGameMode().name() + ";"
                    + l.getWorld().getName() + ";" + l.getX() + ";" + safeY(l) + ";" + l.getZ());
            p.closeInventory();
            p.setGameMode(GameMode.SPECTATOR);
        }
    }

    /** How high above this floor a puppet's feet can be without its head being in the ceiling. */
    private static float headroom(Location floor) {
        RayTraceResult hit = floor.getWorld().rayTraceBlocks(floor.clone().add(0, 1, 0), new Vector(0, 1, 0), 7,
                FluidCollisionMode.NEVER, true);
        if (hit == null) return 5;
        return (float) Math.max(FinisherAnims.MACE_CONTACT, hit.getHitPosition().getY() - floor.getY() - 2.2);
    }

    private static double safeY(Location l) {
        Location ground = floor(l);
        return ground == null ? l.getY() : ground.getY();
    }

    private void tick() {
        for (Cut c : new ArrayList<>(cuts)) {
            if (c.camera == null) continue;          // not begun yet
            if (!c.killer.isOnline() || !c.victim.isOnline()) { finish(c, true); continue; }
            c.ticks++;
            advance(c);
            if (c.age >= c.plan.frames.length) { finish(c, true); continue; }
            render(c);
            Location view = shot(c, c.age);
            float shake = shake(c);
            view.add(0, shake, 0);
            c.camera.setTeleportDuration(shake == 0 ? 3 : 1);      // smoothing would swallow the shake
            c.camera.teleport(view);
            for (Player p : new Player[]{c.killer, c.victim})
                if (c.ticks >= 2 && p.getGameMode() == GameMode.SPECTATOR && p.getSpectatorTarget() != c.camera)
                    p.setSpectatorTarget(c.camera);
        }
    }

    /** Moves through the plan faster than real time, stopping for a beat on each hit. */
    private void advance(Cut c) {
        if (c.freeze > 0) { c.freeze--; return; }
        float speed = (float) Math.max(0.5, Math.min(4, plugin.getConfig().getDouble("kill-speed", 2.2)));
        // the walk-off after the body has landed goes by even quicker
        if (c.age > c.plan.approach + c.style.finish + 24) speed *= 1.3f;
        c.clock += speed;
        while (c.age < (int) c.clock) {
            c.age++;
            if (c.age >= c.plan.frames.length) return;
            effects(c);                     // every frame, so no sound or hit gets skipped
            int t = c.age - c.plan.approach;
            if (t == c.style.impact || c.style == Weapon.MACE && t == FinisherAnims.MACE_AGAIN) {
                c.freeze = 3;
                c.clock = c.age;
                return;
            }
        }
    }

    /** How far the camera can sit out to one side before hitting something. */
    private double room(Cut c, int side) {
        Location from = loc(c, 0, 1.2f, 0);
        Vector dir = loc(c, 3 * side, 1.4f, 0).toVector().subtract(from.toVector());
        RayTraceResult hit = from.getWorld().rayTraceBlocks(from, dir.clone().normalize(), dir.length(),
                FluidCollisionMode.NEVER, true);
        return hit == null ? dir.length() : hit.getHitPosition().distance(from.toVector());
    }

    /**
     * One continuous camera move: a smooth curve through a handful of viewpoints.
     * Each row is time, right, up, along, look up, look along.
     */
    private static float[][] path(Cut c) {
        int hit = c.plan.approach + c.style.impact, fall = c.plan.approach + c.style.finish;
        int end = c.plan.frames.length;
        boolean mace = c.style == Weapon.MACE;      // starts wide and looking up, to see them coming down
        return new float[][]{
                mace ? new float[]{0, 5.2f, 1.6f, -2.8f, 2.7f, -0.9f} : new float[]{0, 1.1f, 2.0f, -3.5f, 1.1f, -0.4f},
                mace ? new float[]{hit - 12, 4.6f, 1.7f, -2.2f, 2.2f, -0.7f}
                        : new float[]{hit - 12, 2.7f, 1.6f, -1.9f, 1.15f, -0.45f},
                {hit + 6, 3.0f, 1.35f, -0.9f, 1.05f, -0.25f},
                {fall + 8, 3.1f, 1.3f, 0.3f, 0.8f, 0.15f},
                {(fall + 8 + end) / 2f, 2.3f, 1.9f, 1.8f, 0.45f, 0.4f},
                {end, 0.9f, 2.6f, 2.7f, 0.25f, 0.55f},
        };
    }

    /** Catmull-Rom through the rows, so the camera never stops dead or jerks at a viewpoint. */
    private static float[] sample(float[][] k, float t) {
        int i = 0;
        while (i < k.length - 2 && t > k[i + 1][0]) i++;
        float span = k[i + 1][0] - k[i][0];
        float u = Math.max(0, Math.min(1, (t - k[i][0]) / span)), u2 = u * u, u3 = u2 * u;
        float[] out = new float[6];
        for (int j = 1; j < 6; j++) {
            float m0 = i == 0 ? 0 : (k[i + 1][j] - k[i - 1][j]) / (k[i + 1][0] - k[i - 1][0]) * span;
            float m1 = i + 2 >= k.length ? 0 : (k[i + 2][j] - k[i][j]) / (k[i + 2][0] - k[i][0]) * span;
            out[j] = (2 * u3 - 3 * u2 + 1) * k[i][j] + (u3 - 2 * u2 + u) * m0
                    + (-2 * u3 + 3 * u2) * k[i + 1][j] + (u3 - u2) * m1;
        }
        return out;
    }

    /** A hard jolt of the camera that dies away, for the mace blows. */
    private static float shake(Cut c) {
        if (c.style != Weapon.MACE) return 0;
        int t = c.age - c.plan.approach;
        for (int blow : new int[]{c.style.impact, FinisherAnims.MACE_AGAIN}) {
            int since = t - blow;
            if (since >= 0 && since < 8) return (since % 2 == 0 ? -0.22f : 0.22f) * (1 - since / 8f);
        }
        return 0;
    }

    /** Camera position and aim for a tick. */
    private Location shot(Cut c, int t) {
        float[] v = sample(path(c), t);
        Location pos = loc(c, v[1] * c.side, v[2], v[3]), look = loc(c, 0, v[4], v[5]);
        Vector dir = pos.toVector().subtract(look.toVector());
        double len = dir.length();
        RayTraceResult hit = look.getWorld().rayTraceBlocks(look, dir.clone().normalize(), len, FluidCollisionMode.NEVER, true);
        if (hit != null)                            // don't film from inside a wall
            pos = hit.getHitPosition().toLocation(look.getWorld()).subtract(dir.normalize().multiply(0.25));
        pos.setDirection(look.toVector().subtract(pos.toVector()));
        return pos;
    }

    private void render(Cut c) {
        Timeline.Frame f = c.plan.frames[c.age];
        Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(-c.yaw));
        int blend = c.age == 0 ? 0 : Math.max(0, Math.min(1, plugin.getConfig().getInt("client-interpolation", 2)));   // snappy
        c.killerPuppet.pose(f.killer, world(c, turn, f.killerFeet), c.yaw + f.killerYaw, blend);
        c.victimPuppet.pose(f.victim, world(c, turn, f.victimFeet), c.yaw + f.victimYaw, blend);

        Vector3f pos = world(c, turn, f.weapon);
        Quaternionf aim = new Quaternionf(turn).mul(f.aim);
        // axe and pickaxe heads must lead the swing; the others are turned a quarter round the handle
        if (c.style != Weapon.AXE && c.style != Weapon.PICKAXE) aim.rotateZ((float) Math.toRadians(90));
        // lay the sprite's diagonal along the handle
        aim.rotateX((float) Math.toRadians(90)).rotateZ((float) Math.toRadians(-45));
        // FIXED turns the model round once more than the other display types, so turn it back
        if (c.style == Weapon.SPEAR) aim.rotateY((float) Math.PI);
        Location a = c.held.getLocation();
        Vector3f offset = pos.sub((float) a.getX(), (float) a.getY(), (float) a.getZ());
        c.held.setInterpolationDelay(0);
        c.held.setInterpolationDuration(blend);
        float size = c.style.scale;
        c.held.setTransformation(new Transformation(offset, aim, new Vector3f(size, size, size), new Quaternionf()));
    }

    private static Vector3f world(Cut c, Quaternionf turn, Vector3f stage) {
        return turn.transform(new Vector3f(stage)).add(c.base);
    }

    private void effects(Cut c) {
        World w = c.victimWas.getWorld();
        Weapon style = c.style;
        int t = c.age - c.plan.approach;
        Timeline.Frame f = c.plan.frames[c.age];
        Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(-c.yaw));
        Vector3f tip = world(c, turn, f.tip);
        Location point = new Location(w, tip.x, tip.y, tip.z);
        Location chest = loc(c, 0, 1.15f, 0);

        switch (style) {
            case SWORD -> {
                if (t == style.impact - 4) w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
                if (t == style.finish) w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.4f, 0.7f);
            }
            case AXE -> {
                if (t == style.impact - 4) w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 0.6f);
                if (t == style.impact) w.playSound(chest, Sound.ITEM_AXE_STRIP, 1.4f, 0.6f);
                if (t == style.finish - 6) w.playSound(chest, Sound.ITEM_AXE_SCRAPE, 1f, 0.7f);
            }
            case PICKAXE -> {
                if (t == 17 || t == 31) {
                    w.playSound(chest, Sound.BLOCK_STONE_HIT, 1.4f, 0.8f);
                    w.playSound(chest, Sound.ENTITY_PLAYER_HURT, 0.8f, 1f);
                    w.spawnParticle(Particle.CRIT, point, 8, 0.1, 0.1, 0.1, 0.15);
                }
                if (t == style.impact) w.playSound(chest, Sound.BLOCK_STONE_BREAK, 1.6f, 0.7f);
            }
            case SHOVEL -> {
                if (t == style.impact - 3) w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f);
                if (t == style.impact) w.playSound(chest, Sound.BLOCK_ANVIL_LAND, 0.5f, 1.7f);
                for (int pat : FinisherAnims.PATS)
                    if (t == pat) {
                        w.playSound(chest, Sound.ITEM_SHOVEL_FLATTEN, 1.3f, 0.8f);
                        w.spawnParticle(Particle.BLOCK, loc(c, 0, 0.2f, 0.4f), 25, 0.25, 0.05, 0.35, 0,
                                Material.DIRT.createBlockData());
                    }
            }
            case MACE -> {
                if (t == 2) w.playSound(chest, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 0.6f);
                if (t == style.impact - 5 || t == FinisherAnims.MACE_AGAIN - 4)
                    w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.3f, 0.5f);
                boolean first = t == style.impact;
                if (first || t == FinisherAnims.MACE_AGAIN) {
                    Location down = new Location(w, point.getX(), c.base.y + 0.15, point.getZ());
                    w.playSound(down, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1.6f, first ? 0.8f : 0.6f);
                    w.playSound(down, Sound.BLOCK_BONE_BLOCK_BREAK, 1.6f, 0.6f);
                    w.playSound(down, Sound.BLOCK_ANVIL_LAND, 0.35f, 0.5f);
                    w.spawnParticle(Particle.EXPLOSION, down, 1);
                    w.spawnParticle(Particle.BLOCK, down, first ? 70 : 110, 0.5, 0.1, 0.5, 0.1,
                            w.getBlockAt(loc(c, 0, -0.2f, 0)).getBlockData());
                    w.spawnParticle(Particle.CLOUD, down, 24, 0.4, 0.05, 0.4, 0.14);
                    w.spawnParticle(Particle.DAMAGE_INDICATOR, first ? point : down, 28, 0.25, 0.2, 0.25, 0.35);
                    if (!first) {
                        w.playSound(down, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.4f, 0.6f);
                        w.playSound(down, Sound.ENTITY_PLAYER_HURT, 1f, 0.6f);
                    }
                }
            }
            case SPEAR -> {
                if (t == style.impact - 4) w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 1.2f);
                if (t == 41) w.playSound(chest, Sound.ENTITY_PLAYER_HURT, 0.8f, 0.7f);
                if (t == style.finish) w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.2f, 0.8f);
            }
        }

        if (t == style.impact) {
            w.playSound(chest, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.2f, 0.8f);
            w.playSound(chest, Sound.ENTITY_PLAYER_HURT, 1f, 0.9f);
            w.spawnParticle(Particle.DAMAGE_INDICATOR, point, 10, 0.15, 0.2, 0.15, 0.1);
            var times = Title.Times.times(java.time.Duration.ofMillis(150), java.time.Duration.ofMillis(1800),
                    java.time.Duration.ofMillis(500));
            c.victim.showTitle(Title.title(Component.empty(), Component.text(
                    (c.from == From.BACK ? style.behind : style.front) + c.killer.getName(), NamedTextColor.RED), times));
        }
        if (t == style.finish + 15 && style != Weapon.MACE) {
            w.playSound(chest, Sound.ENTITY_PLAYER_BIG_FALL, 1.2f, 0.8f);
            w.spawnParticle(Particle.CLOUD, loc(c, 0, 0.1f, 0.9f), 14, 0.4, 0.05, 0.4, 0.02);
        }
    }

    // ------------------------------------------------------------ ending

    private void finish(Cut c, boolean kill) {
        if (!cuts.remove(c)) return;
        c.over = true;
        busy.remove(c.killer.getUniqueId());
        busy.remove(c.victim.getUniqueId());
        restore(c.killer);
        restore(c.victim);
        if (c.camera != null) c.camera.remove();
        if (c.killerPuppet != null) c.killerPuppet.remove();

        // leave the body if the cutscene reached the fall
        if (fallen(c) && plugin.isEnabled()) {
            Puppet body = c.victimPuppet;
            ItemDisplay stuck = c.style.stays() ? c.held : null;
            if (stuck != null) leftovers.add(stuck);
            else c.held.remove();
            long stay = Math.max(1, plugin.getConfig().getInt("body-seconds", 30)) * 20L;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                body.remove();
                if (stuck != null) { stuck.remove(); leftovers.remove(stuck); }
                bodies.remove(body);
            }, stay);
            bodies.add(body);
        } else {
            if (c.victimPuppet != null) c.victimPuppet.remove();
            if (c.held != null) c.held.remove();
        }
        if (kill) kill(c);
    }

    private final Set<Puppet> bodies = new HashSet<>();

    private static boolean fallen(Cut c) { return c.plan != null && c.age > c.plan.approach + c.style.finish; }

    private void kill(Cut c) {
        Player v = c.victim;
        if (v.isDead()) return;
        dying.add(v.getUniqueId());
        // hide the real death flop so only the posed body is seen
        List<Player> viewers = new ArrayList<>(v.getWorld().getPlayers());
        viewers.remove(v);
        if (fallen(c)) viewers.forEach(o -> o.hidePlayer(plugin, v));
        v.setNoDamageTicks(0);
        v.damage(10_000, DamageSource.builder(DamageType.PLAYER_ATTACK)
                .withCausingEntity(c.killer).withDirectEntity(c.killer).build());
        if (!v.isDead()) v.setHealth(0);
        dying.remove(v.getUniqueId());
        if (plugin.isEnabled())
            Bukkit.getScheduler().runTaskLater(plugin, () -> viewers.forEach(o -> {
                if (o.isOnline() && v.isOnline()) o.showPlayer(plugin, v);
            }), 100L);
    }

    /** Puts a player back where they were, in their old game mode. Also used after a crash. */
    private void restore(Player p) {
        String saved = p.getPersistentDataContainer().get(savedKey, PersistentDataType.STRING);
        if (saved == null) return;
        String[] s = saved.split(";");
        if (p.getGameMode() == GameMode.SPECTATOR) p.setSpectatorTarget(null);
        World w = Bukkit.getWorld(s[1]);
        if (w != null) {
            Location back = new Location(w, Double.parseDouble(s[2]), Double.parseDouble(s[3]),
                    Double.parseDouble(s[4]), p.getLocation().getYaw(), 0);
            p.teleport(back);
        }
        p.setFallDistance(0);
        p.setGameMode(GameMode.valueOf(s[0]));
        p.getPersistentDataContainer().remove(savedKey);
    }

    void shutdown() {
        for (Cut c : new ArrayList<>(cuts)) finish(c, false);
        bodies.forEach(Puppet::remove);
        leftovers.forEach(Entity::remove);
    }

    // ------------------------------------------------------------ guards

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && busy(p) && !dying.contains(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onLeaveCamera(PlayerStopSpectatingEntityEvent e) {
        if (busy(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (busy(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Cut c = busy.get(e.getPlayer().getUniqueId());
        if (c != null) finish(c, true);              // logging out doesn't save you
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { restore(e.getPlayer()); }
}
