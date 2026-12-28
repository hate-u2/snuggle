package me.snuggle;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.joml.Vector3f;

/** /piggyback: climb onto someone's back and stay there while they walk about. */
final class Piggyback implements TabExecutor, Listener {
    private static final float SEAT = 1.8f;     // where passengers sit above a standing player's feet

    private static final class Ride {
        Player rider, carrier;
        Puppet puppet;
        Motion motion = new Motion();
        Vector3f origin;        // the carrier's feet, in the puppet's spawn space
        int age;
    }

    private record Request(UUID from, long expires) {}

    private final Snuggle plugin;
    private final Map<UUID, Ride> rides = new HashMap<>();          // both players point at their ride
    private final Map<UUID, Request> requests = new HashMap<>();

    Piggyback(Snuggle plugin) { this.plugin = plugin; }

    boolean involved(Player p) { return rides.containsKey(p.getUniqueId()); }

    private static void msg(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        String first = args.length == 0 ? "" : args[0];
        if (first.isEmpty()) {
            msg(p, "/piggyback <player>, /piggyback accept, /piggyback off", NamedTextColor.LIGHT_PURPLE);
        } else if (first.equalsIgnoreCase("off")) {
            release(p);
        } else if (first.equalsIgnoreCase("accept")) {
            Request r = requests.remove(p.getUniqueId());
            Player rider = r == null || r.expires < System.currentTimeMillis() ? null : Bukkit.getPlayer(r.from);
            if (rider == null) msg(p, "Nothing to accept right now.", NamedTextColor.GRAY);
            else if (!start(rider, p)) msg(p, "That doesn't work right now, try again closer together.", NamedTextColor.RED);
        } else {
            Player o = Bukkit.getPlayerExact(first);
            if (o == null || !p.canSee(o)) msg(p, "That player isn't online.", NamedTextColor.RED);
            else if (o.equals(p)) msg(p, "You can't ride yourself.", NamedTextColor.RED);
            else if (!allowed(p, o)) msg(p, "You can't climb on " + o.getName() + " right now. Stand close to them.", NamedTextColor.RED);
            else {
                requests.put(o.getUniqueId(), new Request(p.getUniqueId(), System.currentTimeMillis() + 30_000));
                msg(p, "Asked " + o.getName() + "...", NamedTextColor.GRAY);
                o.sendMessage(Component.text(p.getName() + " wants a piggyback. ", NamedTextColor.LIGHT_PURPLE)
                        .append(Component.text("[Accept]", NamedTextColor.GREEN)
                                .clickEvent(ClickEvent.runCommand("/piggyback accept"))));
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        List<String> found = new ArrayList<>(List.of("accept", "off"));
        for (Player o : Bukkit.getOnlinePlayers())
            if (o != sender && (!(sender instanceof Player p) || p.canSee(o))) found.add(o.getName());
        found.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(args[0].toLowerCase(Locale.ROOT)));
        return found;
    }

    private boolean free(Player p) {
        return p.isOnline() && !p.isDead() && !involved(p) && !plugin.busy(p) && !p.isInsideVehicle()
                && p.getPassengers().isEmpty() && !p.isSleeping() && !p.isGliding() && !p.isSwimming()
                && !p.isInvisible() && p.getGameMode() != GameMode.SPECTATOR;
    }

    private boolean allowed(Player rider, Player carrier) {
        return rider.hasPermission("snuggle.use") && free(rider) && free(carrier) && !plugin.blocked(rider, carrier)
                && rider.getWorld().equals(carrier.getWorld())
                && rider.getLocation().distanceSquared(carrier.getLocation()) <= 9;
    }

    private boolean start(Player rider, Player carrier) {
        if (!allowed(rider, carrier)) return false;
        Ride r = new Ride();
        r.rider = rider;
        r.carrier = carrier;
        Location at = carrier.getLocation().add(0, SEAT, 0);
        r.origin = new Vector3f((float) at.getX(), (float) at.getY() - SEAT, (float) at.getZ());
        if (!carrier.addPassenger(rider)) return false;
        r.puppet = new Puppet(plugin, rider, at, plugin.hidesHead(rider));
        rides.put(rider.getUniqueId(), r);
        rides.put(carrier.getUniqueId(), r);
        render(r);
        r.puppet.mount(carrier);            // riding along means the client moves it, with no lag
        plugin.hide(rider);
        msg(rider, "Comfy? Sneak to hop off.", NamedTextColor.LIGHT_PURPLE);
        msg(carrier, "/piggyback off to put them down.", NamedTextColor.GRAY);
        return true;
    }

    private void render(Ride r) {
        Pose pose = r.motion.step(Anims.piggyback(r.age), 1f, false, r.age, 1);
        int blend = Math.max(0, Math.min(5, plugin.getConfig().getInt("client-interpolation", 2)));
        r.puppet.pose(pose, r.origin, r.carrier.getBodyYaw(), blend);
    }

    void release(Player p) {
        Ride r = rides.get(p.getUniqueId());
        if (r != null) end(r);
    }

    private void end(Ride r) {
        if (rides.remove(r.rider.getUniqueId()) == null) return;
        rides.remove(r.carrier.getUniqueId());
        r.puppet.remove();
        if (r.carrier.equals(r.rider.getVehicle())) r.carrier.removePassenger(r.rider);
        plugin.show(r.rider);
        if (!plugin.isEnabled()) return;
        // set them down behind, not inside the carrier
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!r.rider.isOnline() || r.rider.isDead() || r.rider.isInsideVehicle()
                    || !r.rider.getWorld().equals(r.carrier.getWorld())
                    || r.rider.getLocation().distanceSquared(r.carrier.getLocation()) > 16) return;
            Location down = r.carrier.getLocation();
            double yaw = Math.toRadians(r.carrier.getBodyYaw());
            Location behind = down.clone().add(Math.sin(yaw) * 0.8, 0, -Math.cos(yaw) * 0.8);
            if (behind.getBlock().isPassable() && behind.clone().add(0, 1, 0).getBlock().isPassable()) down = behind;
            down.setRotation(r.rider.getLocation().getYaw(), r.rider.getLocation().getPitch());
            r.rider.teleport(down);
            r.rider.setFallDistance(0);
        });
    }

    void tick() {
        for (Ride r : new ArrayList<>(new HashSet<>(rides.values()))) {
            Player c = r.carrier;
            if (!c.isOnline() || !r.rider.isOnline() || c.isDead() || r.rider.isDead() || !c.equals(r.rider.getVehicle())
                    || c.isSleeping() || c.isGliding() || c.isSwimming() || c.isInsideVehicle() || c.isInvisible()
                    || c.getGameMode() == GameMode.SPECTATOR) {
                end(r);
                continue;
            }
            r.age++;
            render(r);
            if (r.age % 20 == 0) plugin.sendGear(r.rider, false);
            if (r.age > Anims.CLIMB_TICKS && r.age % 70 == 0)
                c.getWorld().spawnParticle(Particle.HEART, c.getLocation().add(0, 2.4, 0), 1, 0.2, 0.1, 0.2, 0);
        }
    }

    void shutdown() {
        for (Ride r : new ArrayList<>(new HashSet<>(rides.values()))) end(r);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Ride r = rides.get(p.getUniqueId());
        if (r != null && r.rider.equals(p) && r.carrier.equals(e.getDismounted())) end(r);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Ride r = rides.get(p.getUniqueId());
        if (r == null) return;
        // riding under a low ceiling shouldn't hurt: cancel it and hop down
        if (r.rider.equals(p) && e.getCause() == EntityDamageEvent.DamageCause.SUFFOCATION) e.setCancelled(true);
        end(r);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) { release(e.getPlayer()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        release(e.getPlayer());
        requests.remove(e.getPlayer().getUniqueId());
    }
}
