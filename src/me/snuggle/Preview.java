package me.snuggle;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.joml.Vector3f;

/** /snuggletest: loops any animation on puppets in front of you, so no second player is needed. */
final class Preview implements TabExecutor, Listener {

    private static final List<String> NAMES = List.of("kiss", "deep", "hug", "dap", "bigdap", "pet", "lap",
            "lean", "nuzzle", "smooch", "sleepy", "deepsofa", "bed", "bed3", "bed4", "bed4row",
            "wall", "wall3", "wall4",
            "bed5", "bed6", "wall5", "wall6", "piggyback");
    private static final int PAUSE = 30, HOLD = 160;

    private static final class Show {
        String name;
        boolean all;
        int age;
        float yaw;                  // direction the viewer was looking
        Vector3f center;
        Location anchor;
        Player other;               // skin for every second puppet
        Puppet[] puppets;
        Motion[] motions;
    }

    private final Snuggle plugin;
    private final Map<UUID, Show> shows = new HashMap<>();

    Preview(Snuggle plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        String name = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (name.equals("stop")) {
            stop(p.getUniqueId());
            return true;
        }
        if (!name.equals("all") && !NAMES.contains(name)) {
            p.sendMessage(Component.text("/snuggletest <" + String.join("|", NAMES) + "|all|stop> [player for 2nd skin]",
                    NamedTextColor.LIGHT_PURPLE));
            return true;
        }
        stop(p.getUniqueId());
        Show s = new Show();
        s.all = name.equals("all");
        s.name = s.all ? NAMES.get(0) : name;
        s.other = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        if (s.other == null) s.other = p;
        Location l = p.getLocation();
        s.yaw = l.getYaw();
        double rad = Math.toRadians(s.yaw);
        s.center = new Vector3f((float) (l.getX() - Math.sin(rad) * 3), (float) l.getY(),
                (float) (l.getZ() + Math.cos(rad) * 3));
        s.anchor = new Location(l.getWorld(), s.center.x, s.center.y + 1.2, s.center.z);
        shows.put(p.getUniqueId(), s);
        spawn(p, s);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return null;
        List<String> found = new ArrayList<>(NAMES);
        found.add("all");
        found.add("stop");
        found.removeIf(n -> !n.startsWith(args[0].toLowerCase(Locale.ROOT)));
        return found;
    }

    private static int people(String name) {
        char last = name.charAt(name.length() - 1);
        if (name.equals("bed4row")) return 4;
        return (name.startsWith("bed") || name.startsWith("wall")) && Character.isDigit(last) ? last - '0' : 2;
    }

    private static int length(String name) {
        return switch (name) {
            case "kiss" -> Anims.KISS_TICKS;
            case "deep" -> Anims.DEEP_TICKS;
            case "dap", "bigdap" -> Anims.DAP_TICKS;
            case "hug" -> HOLD + Anims.HUG_LEAVE_TICKS;
            case "pet" -> HOLD + Anims.PET_LEAVE_TICKS;
            default -> 300;
        };
    }

    private void spawn(Player p, Show s) {
        int n = people(s.name);
        s.age = 0;
        s.puppets = new Puppet[n];
        s.motions = new Motion[n];
        for (int i = 0; i < n; i++) {
            s.puppets[i] = new Puppet(plugin, i % 2 == 0 ? p : s.other, s.anchor, false);
            s.motions[i] = new Motion();
        }
        p.sendActionBar(Component.text("Previewing " + s.name + " (/snuggletest stop)", NamedTextColor.GRAY));
        render(s);
    }

    private static void remove(Show s) {
        for (Puppet puppet : s.puppets) puppet.remove();
    }

    private void stop(UUID id) {
        Show s = shows.remove(id);
        if (s != null) remove(s);
    }

    void shutdown() {
        for (UUID id : new ArrayList<>(shows.keySet())) stop(id);
    }

    void tick() {
        for (var entry : new ArrayList<>(shows.entrySet())) {
            Player p = Bukkit.getPlayer(entry.getKey());
            Show s = entry.getValue();
            if (p == null || !s.other.isOnline()) { stop(entry.getKey()); continue; }
            s.age++;
            if (s.age >= length(s.name) + PAUSE) {
                remove(s);
                if (s.all) s.name = NAMES.get((NAMES.indexOf(s.name) + 1) % NAMES.size());
                spawn(p, s);
            } else {
                render(s);
            }
        }
    }

    /** Same placement rules as the real scenes, with the viewer's facing standing in for chairs and beds. */
    private void render(Show s) {
        int t = Math.min(s.age, length(s.name));
        float face = s.yaw + 180;                           // looking back at the viewer
        double rad = Math.toRadians(face);
        Vector3f forward = new Vector3f((float) -Math.sin(rad), 0, (float) Math.cos(rad));
        Vector3f right = new Vector3f((float) -Math.cos(rad), 0, (float) -Math.sin(rad));
        int blend = Math.max(0, Math.min(5, plugin.getConfig().getInt("client-interpolation", 2)));
        boolean smooth = plugin.getConfig().getBoolean("follow-through", true);

        for (int i = 0; i < s.puppets.length; i++) {
            Vector3f feet = new Vector3f(s.center);
            float yaw = face;
            boolean lying = false;
            Pose pose;
            switch (s.name) {
                case "kiss", "deep", "hug", "dap", "bigdap", "pet" -> {
                    float half = s.name.endsWith("dap") ? 0.55f : s.name.equals("pet") ? 0.375f
                            : s.name.equals("hug") ? 0.17f : 0.335f;
                    float walk = 0.6f;
                    int dir = i == 0 ? 1 : -1;              // side on to the viewer
                    feet.add(new Vector3f(right).mul(-dir * (half + walk)));
                    yaw = face - 90 * dir;
                    pose = switch (s.name) {
                        case "kiss" -> Anims.kiss(i, t, walk);
                        case "deep" -> Anims.deepKiss(i, t, walk);
                        case "hug" -> Anims.hug(i, t, walk, HOLD);
                        case "pet" -> Anims.pet(i, t, walk, HOLD);
                        default -> Anims.dap(i, t, walk, s.name.equals("bigdap"));
                    };
                }
                case "lean", "nuzzle", "smooch", "sleepy", "deepsofa" -> {
                    int side = i == 0 ? 1 : -1;
                    feet.y -= 0.5f;                         // sit on the ground instead of a stair
                    feet.add(new Vector3f(right).mul(-side * 0.31f));
                    pose = Anims.sofa(s.name.equals("deepsofa") ? "deep" : s.name, i, side, t);
                }
                case "lap" -> {
                    feet.y -= 0.5f;
                    if (i == 1) {
                        yaw = face + 90;
                        feet.add(new Vector3f(forward).mul(0.27f)).add(new Vector3f(right).mul(0.93f));
                    }
                    lying = true;
                    pose = Anims.lap(i, 1, t);
                }
                default -> {                                // bed and wall groups
                    lying = true;
                    Vector3f couple = new Vector3f(s.center).add(new Vector3f(0, 0.1f, 0));
                    String layout = s.name.equals("wall") ? "wall2" : s.name;
                    WallCuddle.Spot spot = Groups.spots(layout, couple, face, t).get(i);
                    feet = spot.feet();
                    yaw = spot.yaw();
                    pose = spot.pose();
                }
            }
            if (smooth) pose = s.motions[i].step(pose, s.name.endsWith("dap") ? 1.8f : 1f, !lying, s.age, i);
            s.puppets[i].pose(pose, feet, yaw, blend);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { stop(e.getPlayer().getUniqueId()); }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) { stop(e.getPlayer().getUniqueId()); }
}
