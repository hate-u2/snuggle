package me.snuggle;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.joml.Vector3f;

public final class Snuggle extends JavaPlugin implements Listener {

    private enum Kind { KISS, DEEP, SOFA, HUG, BED, DAP, PET, LAP }

    private static final class Actor {
        Player player;
        Puppet puppet;
        Location start;
        Vector3f feet;
        float yaw;
        int side = 1;
        Motion motion;
        Pose shown, fadeFrom;   // for gliding between sofa poses
        String style;
        int fade;
        float turn;             // how far the player was facing away from the meeting direction
        // only for people who joined a bed cuddle from a neighbouring bed
        int column, level;      // beds-worth of spacing to the couple's right (+) or left (-); 1 = lying on top
        int joined;             // scene age when they joined
        int role;               // place in a wall pile, see WallCuddle
    }

    private static final class Scene {
        Kind kind;
        Actor[] actors = {new Actor(), new Actor()};   // 0 and 1 are the couple, bed scenes can grow to 6
        int age;
        int wallSide;           // 0 = lying pile, otherwise which way the lap sleeper stretches
        boolean wide;           // bed scenes: there's a second bed on that side
        Vector3f wallSeat;      // where the one against the wall sits
        float walk;
        String style = Anims.CUDDLES[0];
        boolean chosen;
        int leave = 100_000;    // hugs and pets: tick they started letting go
        boolean bigDap = ThreadLocalRandom.current().nextInt(10) == 0;
    }

    private record Request(UUID from, boolean kiss, boolean deep, boolean pet, long expires) {}

    private final Map<UUID, Scene> inScene = new HashMap<>();
    private final Set<Scene> scenes = new LinkedHashSet<>();
    private final Map<UUID, Set<UUID>> blocks = new HashMap<>();
    private final Map<UUID, Request> requests = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Set<UUID> hideHead = new HashSet<>();
    private final Set<Entity> seats = new HashSet<>();
    private NamespacedKey hiddenKey;
    private NamespacedKey puppyKey;       // set on players who'd rather be a puppy than purr
    private int clock;
    private Finisher finisher;
    private Preview preview;
    private Piggyback piggyback;
    private NamespacedKey lockKey;       // walk speed to give back after an animation

    @Override
    public void onEnable() {
        saveDefaultConfig();
        hiddenKey = new NamespacedKey(this, "hidden");
        puppyKey = new NamespacedKey(this, "puppy");
        loadBlocks();
        lockKey = new NamespacedKey(this, "walkspeed");
        finisher = new Finisher(this);
        piggyback = new Piggyback(this);
        Objects.requireNonNull(getCommand("piggyback")).setExecutor(piggyback);
        getServer().getPluginManager().registerEvents(piggyback, this);
        preview = new Preview(this);
        Objects.requireNonNull(getCommand("snuggletest")).setExecutor(preview);
        getServer().getPluginManager().registerEvents(preview, this);
        getServer().getPluginManager().registerEvents(finisher, this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
        if (getServer().getPluginManager().getPlugin("Kiss") != null)
            getLogger().warning("Remove the old Kiss jar, Snuggle replaces it.");
    }

    @Override
    public void onDisable() {
        if (finisher != null) finisher.shutdown();
        if (preview != null) preview.shutdown();
        if (piggyback != null) piggyback.shutdown();
        for (Scene s : new ArrayList<>(scenes)) end(s);
        for (Entity seat : new ArrayList<>(seats)) seat.remove();
        seats.clear();
    }

    // ------------------------------------------------------------ commands

    private static void msg(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Only players can use this.");
            return true;
        }
        if (command.getName().equals("dap")) {
            if (!p.hasPermission("snuggle.use")) msg(p, "You don't have permission to do that.", NamedTextColor.RED);
            else if (args.length == 0) msg(p, "/dap <player>", NamedTextColor.GRAY);
            else dap(p, args[0]);
            return true;
        }
        if (command.getName().equals("pet")) {
            if (!p.hasPermission("snuggle.use")) msg(p, "You don't have permission to do that.", NamedTextColor.RED);
            else if (args.length == 0) msg(p, "/pet <player> (both sit down for lap pets), /pet sound cat|puppy", NamedTextColor.LIGHT_PURPLE);
            else if (args[0].equalsIgnoreCase("sound")) petSound(p, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "");
            else askPet(p, args[0]);
            return true;
        }
        boolean kiss = command.getName().equals("kiss");
        if (!p.hasPermission(kiss ? "kiss.use" : "snuggle.use")) {
            msg(p, "You don't have permission to do that.", NamedTextColor.RED);
            return true;
        }
        String first = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (first) {
            case "" -> msg(p, kiss ? "/kiss <player> [deep], /kiss block|unblock <player>, /kiss blocklist"
                    : "/cuddle <player>, /cuddle accept, /cuddle pose <name>, /cuddle stop, /cuddle head",
                    NamedTextColor.LIGHT_PURPLE);
            case "block", "unblock" -> block(p, args, first.equals("block"));
            case "blocklist" -> {
                List<String> names = blocks.getOrDefault(p.getUniqueId(), Set.of()).stream()
                        .map(id -> Objects.requireNonNullElse(Bukkit.getOfflinePlayer(id).getName(), "?"))
                        .sorted(String.CASE_INSENSITIVE_ORDER).toList();
                msg(p, names.isEmpty() ? "You haven't blocked anyone." : "Blocked: " + String.join(", ", names),
                        NamedTextColor.GRAY);
            }
            case "accept" -> accept(p);
            case "stop" -> {
                Scene s = inScene.get(p.getUniqueId());
                if (s != null) leave(s, p);
            }
            case "head" -> {
                boolean hidden = hideHead.add(p.getUniqueId()) || !hideHead.remove(p.getUniqueId());
                msg(p, hidden ? "Your puppet's head is hidden from you (nicer in first person)."
                        : "You can see your puppet's head (nicer in F5).", NamedTextColor.GRAY);
            }
            case "pose" -> {
                Scene s = inScene.get(p.getUniqueId());
                if (s == null || s.kind != Kind.SOFA || args.length < 2
                        || !Arrays.asList(Anims.CUDDLES).contains(args[1].toLowerCase(Locale.ROOT))) {
                    msg(p, "While sofa cuddling: /cuddle pose " + String.join("|", Anims.CUDDLES), NamedTextColor.GRAY);
                } else {
                    s.style = args[1].toLowerCase(Locale.ROOT);
                    s.chosen = true;
                    s.age = 0;
                }
            }
            case "deep" -> {
                if (args.length < 2) msg(p, "Usage: /kiss <player> deep", NamedTextColor.RED);
                else ask(p, args[1], true, true);
            }
            default -> ask(p, args[0], kiss, kiss && args.length > 1 && args[1].equalsIgnoreCase("deep"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equals("dap")) return args.length == 1 ? null : List.of();
        if (command.getName().equals("pet")) {
            List<String> found = new ArrayList<>();
            if (args.length == 1) {
                found.add("sound");
                for (Player o : Bukkit.getOnlinePlayers())
                    if (o != sender && (!(sender instanceof Player p) || p.canSee(o))) found.add(o.getName());
            } else if (args.length == 2 && args[0].equalsIgnoreCase("sound")) {
                found.addAll(List.of("cat", "puppy"));
            }
            String start = args[args.length - 1].toLowerCase(Locale.ROOT);
            found.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(start));
            return found;
        }
        List<String> options = new ArrayList<>();
        boolean kiss = command.getName().equals("kiss");
        if (args.length == 1) {
            options.addAll(kiss ? List.of("block", "unblock", "blocklist", "deep")
                    : List.of("accept", "pose", "stop", "head"));
            for (Player o : Bukkit.getOnlinePlayers())
                if (o != sender && (!(sender instanceof Player p) || p.canSee(o))) options.add(o.getName());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("pose")) {
            options.addAll(List.of(Anims.CUDDLES));
        } else if (args.length == 2 && kiss && !List.of("block", "unblock", "deep").contains(args[0].toLowerCase(Locale.ROOT))) {
            options.add("deep");
        } else if (args.length == 2) {
            return null;
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(typed));
        return options;
    }

    boolean busy(Player p) { return inScene.containsKey(p.getUniqueId()) || finisher.busy(p); }

    boolean hidesHead(Player p) { return hideHead.contains(p.getUniqueId()); }

    void show(Player p) {
        p.setInvisible(false);
        p.getPersistentDataContainer().remove(hiddenKey);
        sendGear(p, true);
    }

    boolean blocked(Player a, Player b) {
        return blocks.getOrDefault(a.getUniqueId(), Set.of()).contains(b.getUniqueId())
                || blocks.getOrDefault(b.getUniqueId(), Set.of()).contains(a.getUniqueId());
    }

    private void ask(Player p, String name, boolean kiss, boolean deep) {
        Player o = Bukkit.getPlayerExact(name);
        if (o == null || !p.canSee(o)) { msg(p, "That player isn't online.", NamedTextColor.RED); return; }
        if (o.equals(p)) {
            msg(p, "You can't " + (kiss ? "kiss" : "cuddle") + " yourself... that's just sad :(", NamedTextColor.RED);
            return;
        }
        if (blocked(p, o)) { msg(p, "You can't " + (kiss ? "kiss " : "cuddle ") + o.getName() + ".", NamedTextColor.RED); return; }
        if (!near(p, o)) { msg(p, "You need to be closer to " + o.getName() + "!", NamedTextColor.RED); return; }
        Scene mine = inScene.get(p.getUniqueId()), theirs = inScene.get(o.getUniqueId());
        boolean together = mine != null && mine == theirs && mine.kind == Kind.SOFA;
        if (kiss && together && !deep) { mine.style = "smooch"; mine.chosen = true; mine.age = 0; return; }
        if (!(together && deep) && (mine != null || theirs != null)) { msg(p, "Someone's a little busy right now ;)", NamedTextColor.RED); return; }
        long now = System.currentTimeMillis();
        if (now - cooldowns.getOrDefault(p.getUniqueId(), 0L) < 8000) {
            msg(p, "Slow down, lover! Wait a few seconds.", NamedTextColor.RED);
            return;
        }
        cooldowns.put(p.getUniqueId(), now);
        // the deep kiss always asks first
        if (kiss && !deep && !getConfig().getBoolean("kiss-needs-accept", false)) { start(p, o, true, false); return; }
        requests.put(o.getUniqueId(), new Request(p.getUniqueId(), kiss, deep, false, now + 30_000));
        msg(p, "Asked " + o.getName() + "...", NamedTextColor.GRAY);
        o.sendMessage(Component.text(p.getName() + " wants to " + (deep ? "deep kiss" : kiss ? "kiss" : "cuddle") + " you. ",
                        NamedTextColor.LIGHT_PURPLE)
                .append(Component.text("[Accept]", NamedTextColor.GREEN)
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/cuddle accept"))));
    }

    private void dap(Player p, String name) {
        Player o = Bukkit.getPlayerExact(name);
        if (o == null || !p.canSee(o)) { msg(p, "That player isn't online.", NamedTextColor.RED); return; }
        if (o.equals(p)) { msg(p, "You can't dap yourself up.", NamedTextColor.RED); return; }
        if (blocked(p, o)) { msg(p, "You can't dap " + o.getName() + " up.", NamedTextColor.RED); return; }
        if (!near(p, o)) { msg(p, "You need to be closer to " + o.getName() + "!", NamedTextColor.RED); return; }
        if (inScene.containsKey(p.getUniqueId()) || inScene.containsKey(o.getUniqueId())) {
            msg(p, "Someone's a little busy right now.", NamedTextColor.RED);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - cooldowns.getOrDefault(p.getUniqueId(), 0L) < 8000) {
            msg(p, "Wait a few seconds.", NamedTextColor.RED);
            return;
        }
        cooldowns.put(p.getUniqueId(), now);
        start(p, o, false, false, Kind.DAP);
    }

    private void petSound(Player p, String choice) {
        var data = p.getPersistentDataContainer();
        switch (choice) {
            case "cat" -> {
                data.remove(puppyKey);
                msg(p, "You'll purr when you're petted :3", NamedTextColor.LIGHT_PURPLE);
            }
            case "puppy" -> {
                data.set(puppyKey, PersistentDataType.BYTE, (byte) 1);
                msg(p, "You're a puppy when you're petted now, woof!", NamedTextColor.LIGHT_PURPLE);
            }
            default -> msg(p, "/pet sound cat|puppy", NamedTextColor.GRAY);
        }
    }

    private void askPet(Player p, String name) {
        Player o = Bukkit.getPlayerExact(name);
        if (o == null || !p.canSee(o)) { msg(p, "That player isn't online.", NamedTextColor.RED); return; }
        if (o.equals(p)) { msg(p, "You can't pet yourself.", NamedTextColor.RED); return; }
        if (blocked(p, o)) { msg(p, "You can't pet " + o.getName() + ".", NamedTextColor.RED); return; }
        if (!near(p, o)) { msg(p, "You need to be closer to " + o.getName() + "!", NamedTextColor.RED); return; }
        Scene mine = inScene.get(p.getUniqueId()), theirs = inScene.get(o.getUniqueId());
        boolean together = mine != null && mine == theirs && mine.kind == Kind.SOFA;
        if (!together && (mine != null || theirs != null)) {
            msg(p, "Someone's a little busy right now ;)", NamedTextColor.RED);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - cooldowns.getOrDefault(p.getUniqueId(), 0L) < 8000) {
            msg(p, "Wait a few seconds.", NamedTextColor.RED);
            return;
        }
        cooldowns.put(p.getUniqueId(), now);
        requests.put(o.getUniqueId(), new Request(p.getUniqueId(), false, false, true, now + 30_000));
        msg(p, "Asked " + o.getName() + "...", NamedTextColor.GRAY);
        o.sendMessage(Component.text(p.getName() + " wants to pet you. ", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text("[Accept]", NamedTextColor.GREEN)
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/cuddle accept"))));
    }

    /** Lap pets if both are sitting, otherwise a standing head pat. */
    private void startPet(Player a, Player b) {
        Scene old = inScene.get(a.getUniqueId());
        if (old != null && old == inScene.get(b.getUniqueId()) && old.kind == Kind.SOFA) end(old);
        if (inScene.containsKey(a.getUniqueId()) || inScene.containsKey(b.getUniqueId()) || !near(a, b)) {
            msg(b, "That doesn't work right now, try again closer together.", NamedTextColor.RED);
            return;
        }
        if (seated(a) != seated(b)) {
            msg(a, "Both stand for head pats, or both sit next to each other for lap pets.", NamedTextColor.RED);
            return;
        }
        if (!seated(a)) { start(a, b, false, false, Kind.PET); return; }
        if (!posable(a) || !posable(b)) return;
        Seat sa = seatOf(a), sb = seatOf(b);
        if (sa.feet.distance(sb.feet) > 1.6f) {
            msg(a, "Sit right next to each other first.", NamedTextColor.RED);
            return;
        }
        double rad = Math.toRadians(sa.yaw);
        Vector3f forward = new Vector3f((float) -Math.sin(rad), 0, (float) Math.cos(rad));
        Vector3f right = new Vector3f((float) -Math.cos(rad), 0, (float) -Math.sin(rad));
        int side = new Vector3f(sb.feet).sub(sa.feet).dot(right) >= 0 ? 1 : -1;
        Scene s = new Scene();
        s.kind = Kind.LAP;
        s.actors[0].player = a;
        s.actors[1].player = b;
        s.actors[0].side = s.actors[1].side = side;
        s.actors[0].yaw = sa.yaw;
        s.actors[0].feet = new Vector3f(sa.feet);
        // lying across: body runs out to their own side, head over the holder's thighs
        s.actors[1].yaw = sa.yaw + 90 * side;
        s.actors[1].feet = new Vector3f(sa.feet).add(forward.mul(0.27f)).add(right.mul(0.93f * side));
        launch(s);
    }

    private void accept(Player p) {
        Request r = requests.remove(p.getUniqueId());
        Player o = r == null ? null : Bukkit.getPlayer(r.from);
        if (o == null || r.expires < System.currentTimeMillis()) {
            msg(p, "Nothing to accept right now.", NamedTextColor.GRAY);
        } else if (r.pet) {
            if (!blocked(p, o)) startPet(o, p);
        } else if (r.deep && !blocked(p, o) && inScene.get(p.getUniqueId()) != null
                && inScene.get(p.getUniqueId()) == inScene.get(o.getUniqueId())
                && inScene.get(p.getUniqueId()).kind == Kind.SOFA) {
            deepOnSofa(inScene.get(p.getUniqueId()), o);
        } else if (blocked(p, o) || !near(o, p)
                || inScene.containsKey(p.getUniqueId()) || inScene.containsKey(o.getUniqueId())) {
            msg(p, "That doesn't work right now, try again closer together.", NamedTextColor.RED);
        } else {
            start(o, p, r.kiss, r.deep);
        }
    }

    /** Plays the deep kiss on a couple already cuddling, with the asker doing the leaning. */
    private void deepOnSofa(Scene s, Player asker) {
        if (s.actors[1].player.equals(asker)) {
            Actor first = s.actors[0];
            s.actors[0] = s.actors[1];
            s.actors[1] = first;
        }
        s.style = "deep";
        s.chosen = true;
        s.age = 0;
    }

    private static boolean near(Player a, Player b) {
        return a.getWorld().equals(b.getWorld()) && a.getLocation().distance(b.getLocation()) <= 4.0;
    }

    private void block(Player p, String[] args, boolean add) {
        if (args.length < 2) { msg(p, "Usage: /kiss " + args[0] + " <player>", NamedTextColor.RED); return; }
        OfflinePlayer o = Bukkit.getPlayerExact(args[1]);
        if (o == null) o = Bukkit.getOfflinePlayerIfCached(args[1]);
        if (o == null) { msg(p, "I don't know a player called " + args[1] + ".", NamedTextColor.RED); return; }
        if (o.getUniqueId().equals(p.getUniqueId())) { msg(p, "You can't " + args[0] + " yourself.", NamedTextColor.RED); return; }
        Set<UUID> set = blocks.computeIfAbsent(p.getUniqueId(), k -> new HashSet<>());
        String n = o.getName() != null ? o.getName() : args[1];
        if (add) {
            boolean changed = set.add(o.getUniqueId());
            msg(p, n + (changed ? " can no longer kiss you." : " is already blocked."),
                    changed ? NamedTextColor.GREEN : NamedTextColor.YELLOW);
            if (o.getPlayer() != null && piggyback.involved(o.getPlayer())) piggyback.release(p);
            Scene s = inScene.get(p.getUniqueId());
            if (s != null && s == inScene.get(o.getUniqueId())) {
                // if the blocked one only joined the group, just they leave
                boolean coupleMember = s.actors[0].player.getUniqueId().equals(o.getUniqueId())
                        || s.actors[1].player.getUniqueId().equals(o.getUniqueId());
                leave(s, coupleMember ? p : o.getPlayer());
            }
        } else {
            boolean changed = set.remove(o.getUniqueId());
            msg(p, n + (changed ? " can kiss you again." : " isn't blocked."),
                    changed ? NamedTextColor.GREEN : NamedTextColor.YELLOW);
        }
        saveBlocks();
    }

    private void loadBlocks() {
        File file = new File(getDataFolder(), "blocks.yml");
        File old = new File(getDataFolder().getParentFile(), "Kiss/blocks.yml");
        if (!file.exists() && old.exists()) {
            try {
                Files.createDirectories(getDataFolder().toPath());
                Files.copy(old.toPath(), file.toPath());
            } catch (IOException e) {
                getLogger().warning("Couldn't copy the old Kiss block list: " + e.getMessage());
            }
        }
        if (!file.exists()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        for (String key : yml.getKeys(false)) {
            Set<UUID> set = new HashSet<>();
            for (String id : yml.getStringList(key)) set.add(UUID.fromString(id));
            blocks.put(UUID.fromString(key), set);
        }
    }

    private void saveBlocks() {
        YamlConfiguration yml = new YamlConfiguration();
        blocks.forEach((id, set) -> {
            if (!set.isEmpty()) yml.set(id.toString(), set.stream().map(UUID::toString).toList());
        });
        try {
            yml.save(new File(getDataFolder(), "blocks.yml"));
        } catch (IOException e) {
            getLogger().warning("Could not save blocks.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------ seats

    /** Sitting on a seat (ours, GSit's...) rather than riding a horse, boat or cart. */
    private static boolean seated(Player p) {
        Entity v = p.getVehicle();
        return v != null && !(v instanceof Vehicle) && !(v instanceof LivingEntity && !(v instanceof ArmorStand));
    }

    private record Seat(Vector3f feet, float yaw) {}

    private static float yawOf(BlockFace f) {
        return switch (f) {
            case SOUTH -> 0;
            case WEST -> 90;
            case NORTH -> 180;
            default -> -90;
        };
    }

    /** Where the puppet of a seated player belongs: snapped to the stair or slab under them. */
    private static Seat seatOf(Player p) {
        Location l = p.getLocation();
        for (double dy : new double[]{0.1, -0.3, 0.45, -0.65}) {
            Block b = l.clone().add(0, dy, 0).getBlock();
            if (b.getBlockData() instanceof Stairs s && s.getHalf() == Bisected.Half.BOTTOM)
                return new Seat(new Vector3f(b.getX() + 0.5f, b.getY(), b.getZ() + 0.5f),
                        yawOf(s.getFacing().getOppositeFace()));
            if (b.getBlockData() instanceof Slab s && s.getType() == Slab.Type.BOTTOM)
                return new Seat(new Vector3f(b.getX() + 0.5f, b.getY(), b.getZ() + 0.5f), l.getYaw());
        }
        return new Seat(new Vector3f((float) l.getX(), (float) l.getY() - 0.45f, (float) l.getZ()), l.getYaw());
    }

    private boolean ownSitting() {
        String mode = String.valueOf(getConfig().get("sitting", "auto"));
        if (mode.equalsIgnoreCase("auto")) return getServer().getPluginManager().getPlugin("GSit") == null;
        return Boolean.parseBoolean(mode);
    }

    @EventHandler(ignoreCancelled = false)
    public void onSit(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND || b == null
                || e.useInteractedBlock() == org.bukkit.event.Event.Result.DENY || !ownSitting()) return;
        if (p.isSneaking() || p.isInsideVehicle() || !p.hasPermission("snuggle.use")
                || !p.getInventory().getItemInMainHand().getType().isAir()) return;
        boolean chair = b.getBlockData() instanceof Stairs s && s.getHalf() == Bisected.Half.BOTTOM
                || b.getBlockData() instanceof Slab sl && sl.getType() == Slab.Type.BOTTOM;
        if (!chair || !b.getRelative(BlockFace.UP).isPassable()
                || p.getLocation().distanceSquared(b.getLocation().add(0.5, 0.5, 0.5)) > 9) return;
        Location at = b.getLocation().add(0.5, 0.5, 0.5);
        if (!at.getWorld().getNearbyEntities(at, 0.3, 0.5, 0.3, seats::contains).isEmpty()) return;
        ArmorStand seat = at.getWorld().spawn(at, ArmorStand.class, a -> {
            a.setMarker(true);
            a.setInvisible(true);
            a.setGravity(false);
            a.setPersistent(false);
        });
        seats.add(seat);
        seat.addPassenger(p);
        e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Scene s = inScene.get(p.getUniqueId());
        if (s != null && (s.kind == Kind.SOFA || s.kind == Kind.LAP)) end(s);
        Entity seat = e.getDismounted();
        if (seats.remove(seat) && isEnabled()) {
            Location up = seat.getLocation().add(0, 0.6, 0);
            getServer().getScheduler().runTask(this, () -> {
                seat.remove();
                if (p.isOnline() && !p.isInsideVehicle() && p.getLocation().distanceSquared(up) < 4) {
                    up.setRotation(p.getLocation().getYaw(), p.getLocation().getPitch());
                    p.teleport(up);
                }
            });
        }
    }

    @EventHandler
    public void onClickPlayer(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Player o)) return;
        if (seated(p) && seated(o) && p.hasPermission("snuggle.use") && !inScene.containsKey(p.getUniqueId())) {
            Request r = requests.get(p.getUniqueId());
            if (r != null && r.from.equals(o.getUniqueId())) accept(p);
            else ask(p, o.getName(), false, false);
        }
    }

    // ------------------------------------------------------------ scenes

    private static boolean posable(Player p) {
        return p.isOnline() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && !p.isInvisible()
                && !p.hasPotionEffect(PotionEffectType.INVISIBILITY) && !p.isGliding() && !p.isSwimming()
                && !p.isSleeping();
    }

    private void start(Player a, Player b, boolean kiss, boolean deep) {
        start(a, b, kiss, deep, null);
    }

    private void start(Player a, Player b, boolean kiss, boolean deep, Kind standing) {
        boolean sofa = standing == null && seated(a) && seated(b);
        if (!posable(a) || !posable(b) || (!sofa && (a.isInsideVehicle() || b.isInsideVehicle()))) {
            msg(a, "You both need to be standing, or both sitting down.", NamedTextColor.RED);
            return;
        }
        if (!sofa && (!a.hasLineOfSight(b) || Math.abs(a.getY() - b.getY()) > 0.6)) {
            msg(a, "You need to be on the same level with nothing in the way.", NamedTextColor.RED);
            return;
        }
        Scene s = new Scene();
        s.actors[0].player = a;
        s.actors[1].player = b;
        if (sofa) {
            s.kind = Kind.SOFA;
            Seat sa = seatOf(a), sb = seatOf(b);
            if (sa.feet.distance(sb.feet) > 1.6f) {
                msg(a, "Sit right next to each other first.", NamedTextColor.RED);
                return;
            }
            double rad = Math.toRadians(sa.yaw);
            Vector3f right = new Vector3f((float) -Math.cos(rad), 0, (float) -Math.sin(rad));
            int side = new Vector3f(sb.feet).sub(sa.feet).dot(right) >= 0 ? 1 : -1;   // b relative to a
            Vector3f mid = new Vector3f(sa.feet).add(sb.feet).mul(0.5f);
            for (int i = 0; i < 2; i++) {
                Actor actor = s.actors[i];
                int mine = i == 0 ? side : -side;
                actor.side = mine;
                actor.yaw = sa.yaw;
                actor.feet = new Vector3f(mid).add(new Vector3f(right).mul(-mine * 0.31f));
            }
            if (kiss) { s.style = deep ? "deep" : "smooch"; s.chosen = true; }
        } else {
            s.kind = standing != null ? standing : !kiss ? Kind.HUG : deep ? Kind.DEEP : Kind.KISS;
            Location la = a.getLocation(), lb = b.getLocation();
            double dx = lb.getX() - la.getX(), dz = lb.getZ() - la.getZ(), d = Math.hypot(dx, dz);
            if (d < 0.05) {
                double rad = Math.toRadians(la.getYaw());
                dx = -Math.sin(rad); dz = Math.cos(rad); d = 0;
            } else {
                dx /= d; dz /= d;
            }
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            // half the distance between the two necks at rest; leaning closes the rest of the gap
            float half = standing == Kind.DAP ? 0.55f : standing == Kind.PET ? 0.375f : kiss ? 0.335f : 0.17f;
            // puppets start exactly where the players are; negative means a small step back
            s.walk = (float) Math.hypot(lb.getX() - la.getX(), lb.getZ() - la.getZ()) / 2 - half;
            for (int k = 0; k < 2; k++) {
                Actor actor = s.actors[k];
                Location at = k == 0 ? la : lb;
                actor.yaw = k == 0 ? yaw : yaw + 180;
                actor.feet = new Vector3f((float) at.getX(), (float) at.getY(), (float) at.getZ());
                float diff = (actor.player.getBodyYaw() - actor.yaw) % 360;
                actor.turn = diff > 180 ? diff - 360 : diff < -180 ? diff + 360 : diff;
            }
        }
        launch(s);
    }

    private void launch(Scene s) {
        for (Actor actor : s.actors)
            if (piggyback.involved(actor.player)) {
                msg(s.actors[0].player, "Hop off the piggyback first.", NamedTextColor.RED);
                return;
            }
        Vector3f c = new Vector3f(s.actors[0].feet).add(s.actors[1].feet).mul(0.5f);
        Location anchor = new Location(s.actors[0].player.getWorld(), c.x, c.y + 1.2, c.z);
        for (Actor actor : s.actors) attach(s, actor, anchor);
        scenes.add(s);
        render(s);
        for (Actor actor : s.actors) hide(actor.player);
        if (s.kind == Kind.KISS || s.kind == Kind.DEEP || s.kind == Kind.HUG || s.kind == Kind.DAP || s.kind == Kind.PET)
            for (Actor actor : s.actors) lock(actor.player);
        if (s.kind == Kind.SOFA || s.kind == Kind.HUG || s.kind == Kind.LAP || s.kind == Kind.PET)
            for (Actor actor : s.actors)
                actor.player.sendActionBar(Component.text("Press F5 to watch. Sneak to let go.", NamedTextColor.GRAY));
    }

    private void attach(Scene s, Actor actor, Location anchor) {
        Player p = actor.player;
        actor.start = p.getLocation();
        actor.motion = new Motion();
        actor.puppet = new Puppet(this, p, anchor, hideHead.contains(p.getUniqueId()));
        inScene.put(p.getUniqueId(), s);
    }

    void hide(Player p) {
        p.getPersistentDataContainer().set(hiddenKey, PersistentDataType.BYTE, (byte) 1);
        p.setInvisible(true);
        sendGear(p, false);
    }

    /** Invisibility doesn't hide armour or held items, so blank them for viewers. Nothing is really removed. */
    void sendGear(Player p, boolean show) {
        EntityEquipment eq = p.getEquipment();
        if (eq == null) return;
        Map<EquipmentSlot, ItemStack> gear = new HashMap<>();
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HAND, EquipmentSlot.OFF_HAND,
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack item = show ? eq.getItem(slot) : null;
            gear.put(slot, item != null ? item : ItemStack.empty());
        }
        for (Player viewer : p.getWorld().getPlayers())
            if (viewer != p && viewer.canSee(p)) viewer.sendEquipmentChange(p, gear);
    }

    // ------------------------------------------------------------ movement lock

    private void lock(Player p) {
        if (p.getPersistentDataContainer().has(lockKey)) return;
        p.getPersistentDataContainer().set(lockKey, PersistentDataType.FLOAT, p.getWalkSpeed());
        p.setSprinting(false);
        p.setWalkSpeed(0);                 // unlike a slowness effect this doesn't zoom the camera
        var jump = p.getAttribute(Attribute.JUMP_STRENGTH);
        if (jump != null)
            jump.addTransientModifier(new AttributeModifier(lockKey, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }

    private void unlock(Player p) {
        Float speed = p.getPersistentDataContainer().get(lockKey, PersistentDataType.FLOAT);
        if (speed == null) return;
        p.setWalkSpeed(speed);
        var jump = p.getAttribute(Attribute.JUMP_STRENGTH);
        if (jump != null) jump.removeModifier(new AttributeModifier(lockKey, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        p.getPersistentDataContainer().remove(lockKey);
    }

    /** Stops water, knockback and the like from sliding a locked player around. Looking stays free. */
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (e instanceof PlayerTeleportEvent || !e.getPlayer().getPersistentDataContainer().has(lockKey)) return;
        Location from = e.getFrom(), to = e.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) return;
        Location held = from.clone();
        held.setY(Math.min(from.getY(), to.getY()));
        held.setYaw(to.getYaw());
        held.setPitch(to.getPitch());
        e.setTo(held);
    }

    /** Ends whatever animation a player is in. */
    void release(Player p) {
        endFor(p);
        piggyback.release(p);
    }

    private void end(Scene s) {
        if (!scenes.remove(s)) return;
        for (Actor actor : s.actors) detach(actor);
    }

    private void detach(Actor actor) {
        Player p = actor.player;
        inScene.remove(p.getUniqueId());
        actor.puppet.remove();
        unlock(p);
        p.setInvisible(false);
        p.getPersistentDataContainer().remove(hiddenKey);
        sendGear(p, true);
    }

    /** Takes one player out. Someone who joined a group leaves alone; if one of the couple goes, it all ends. */
    private void leave(Scene s, Player p) {
        for (int i = 2; i < s.actors.length; i++) {
            if (!s.actors[i].player.getUniqueId().equals(p.getUniqueId())) continue;
            detach(s.actors[i]);
            List<Actor> rest = new ArrayList<>(Arrays.asList(s.actors));
            rest.remove(i);
            s.actors = rest.toArray(new Actor[0]);
            // whoever was lying on the one who left slides down onto the mattress
            for (Actor top : s.actors) {
                if (top.level != 1) continue;
                boolean held = false;
                for (Actor under : s.actors) held |= under != top && under.column == top.column && under.level == 0;
                if (!held) top.level = 0;
            }
            return;
        }
        end(s);
    }

    private void render(Scene s) {
        for (int i = 0; i < s.actors.length; i++) {
            Actor a = s.actors[i];
            Pose pose = switch (s.kind) {
                case KISS -> Anims.kiss(i, s.age, s.walk);
                case DEEP -> Anims.deepKiss(i, s.age, s.walk);
                case HUG -> Anims.hug(i, s.age, s.walk, s.leave);
                case SOFA -> Anims.sofa(s.style, i, a.side, s.age);
                case BED -> Anims.bed(i < 2 ? i : 0, a.side, s.age);      // joiners are placed below
                case DAP -> Anims.dap(i, s.age, s.walk, s.bigDap);
                case PET -> Anims.pet(i, s.age, s.walk, s.leave);
                case LAP -> Anims.lap(i, a.side, s.age);
            };
            if (s.kind == Kind.KISS || s.kind == Kind.DEEP || s.kind == Kind.HUG || s.kind == Kind.DAP || s.kind == Kind.PET) {
                // start facing the way the player was, turn to their partner, and turn back at the end
                int end = s.kind == Kind.PET ? s.leave + Anims.PET_LEAVE_TICKS : s.kind == Kind.DAP ? Anims.DAP_TICKS : s.kind == Kind.KISS ? Anims.KISS_TICKS : s.kind == Kind.DEEP ? Anims.DEEP_TICKS
                        : s.leave + Anims.HUG_LEAVE_TICKS;
                float away = Math.max(1 - s.age / 8f, 1 - (end - 2 - s.age) / 8f);
                float eased = Math.max(0, Math.min(1, away));
                pose.turn += a.turn * eased * eased * (3 - 2 * eased);
            }
            // ease from a plain sit into the cuddle, and between cuddle poses
            if (s.kind == Kind.SOFA) {
                if (a.style != null && !a.style.equals(s.style)) {
                    a.fadeFrom = a.shown;
                    a.fade = 0;
                }
                a.style = s.style;
                if (a.fadeFrom != null) {
                    float k = Math.min(1, ++a.fade / 20f);
                    pose = Pose.lerp(a.fadeFrom, pose, k * k * (3 - 2 * k));
                    if (k >= 1) a.fadeFrom = null;
                } else if (s.age < 20 && a.shown == null) {
                    a.fadeFrom = Anims.sit(s.age, i);       // first time: glide out of a plain sit
                    a.fade = 0;
                }
                if (a.shown == null && a.fadeFrom != null) pose = a.fadeFrom.copy();
                a.shown = pose.copy();
            }
            if (getConfig().getBoolean("follow-through", true)) {
                boolean lying = s.kind == Kind.BED || s.kind == Kind.LAP;
                pose = a.motion.step(pose, s.kind == Kind.DAP ? 1.8f : 1f, !lying, clock, i);
            }
            Vector3f feet = a.feet;
            float yaw = a.yaw;
            if (s.wallSide != 0) {
                // everyone starts flat in their own bed, then sits up or shuffles into place
                boolean shoulder = false;
                for (Actor other : s.actors) shoulder |= other.role == 2;
                WallCuddle.Spot spot = WallCuddle.spot(a.role, s.wallSide, s.wide, shoulder,
                        s.wallSeat, s.actors[0].yaw, s.age);
                float k = ease((s.age - a.joined) / 45f);
                Pose flat = flat();
                Vector3f home = a.role == 1 ? s.actors[0].feet : a.feet;
                float homeYaw = s.actors[0].yaw;
                pose = Pose.lerp(flat, spot.pose(), k);
                feet = new Vector3f(home).lerp(spot.feet(), k);
                yaw = homeYaw + (spot.yaw() - homeYaw) * k;
            } else if (s.kind == Kind.BED && i >= 2) {
                boolean topped = false;
                for (Actor other : s.actors) topped |= other.column == a.column && other.level == 1;
                WallCuddle.Spot spot = Groups.bed(a.column, a.level, topped, s.actors[0].feet, s.actors[0].yaw, s.age);
                float k = ease((s.age - a.joined) / 40f);
                Pose from = flat();
                Vector3f home = a.feet;
                float homeYaw = s.actors[0].yaw;
                if (a.level == 1) {                 // climbs on from just above, never tips upright
                    from = spot.pose().copy();
                    from.y += 0.3f;
                    home = spot.feet();
                    homeYaw = spot.yaw();
                }
                pose = Pose.lerp(from, spot.pose(), k);
                feet = new Vector3f(home).lerp(spot.feet(), k);
                yaw = homeYaw + (spot.yaw() - homeYaw) * k;
            }
            // the client blends between ticks; 0 = old snapping behaviour
            int blend = Math.max(0, Math.min(5, getConfig().getInt("client-interpolation", 2)));
            a.puppet.pose(pose, feet, yaw, blend);
        }
    }

    private static float ease(float t) {
        float k = Math.max(0, Math.min(1, t));
        return k * k * (3 - 2 * k);
    }

    private static Pose flat() {
        Pose p = new Pose();
        p.y = 0;
        p.pitch = 90;
        return p;
    }

    private boolean stillValid(Scene s) {
        // people who joined from another bed drop out on their own
        for (int i = s.actors.length - 1; i >= 2; i--)
            if (!actorValid(s, s.actors[i])) leave(s, s.actors[i].player);
        return actorValid(s, s.actors[0]) && actorValid(s, s.actors[1]);
    }

    private boolean actorValid(Scene s, Actor a) {
        Player p = a.player;
        if (!p.isOnline() || p.isDead() || !p.getWorld().equals(a.start.getWorld())
                || p.getGameMode() == GameMode.SPECTATOR) return false;
        if (s.kind == Kind.BED) return p.isSleeping() && p.getLocation().distanceSquared(a.start) <= 1;
        if (p.getLocation().distanceSquared(a.start) > 0.5) return false;
        return s.kind != Kind.SOFA && s.kind != Kind.LAP || seated(p);
    }

    private void tick() {
        clock++;
        preview.tick();
        piggyback.tick();
        for (Scene s : new ArrayList<>(scenes)) {
            if (!stillValid(s)) { end(s); continue; }
            s.age++;
            if (s.kind == Kind.HUG || s.kind == Kind.PET) {
                if (s.leave > s.age && s.age > 10 && (s.actors[0].player.isSneaking() || s.actors[1].player.isSneaking()))
                    s.leave = s.age;
                int goodbye = s.kind == Kind.PET ? Anims.PET_LEAVE_TICKS : Anims.HUG_LEAVE_TICKS;
                if (s.age >= s.leave + goodbye) { end(s); continue; }
            }
            if (s.kind == Kind.SOFA && s.age >= getConfig().getInt("pose-seconds", 12) * 20 && !s.chosen) {
                int next = (Arrays.asList(Anims.CUDDLES).indexOf(s.style) + 1) % Anims.CUDDLES.length;
                s.style = Anims.CUDDLES[next];
                s.age = 16;
            }
            render(s);
            if (s.age % 20 == 0) for (Actor a : s.actors) sendGear(a.player, false);
            effects(s);
            if (s.kind == Kind.KISS && s.age >= Anims.KISS_TICKS
                    || s.kind == Kind.DEEP && s.age >= Anims.DEEP_TICKS
                    || s.kind == Kind.DAP && s.age >= Anims.DAP_TICKS) end(s);
            // after a deep kiss on the sofa, settle back into the normal cuddle
            if (s.kind == Kind.SOFA && s.style.equals("deep") && s.age >= 130) {
                s.style = "lean";
                s.chosen = false;
                s.age = 0;
            }
        }
        if (clock % 10 == 0 && getConfig().getBoolean("bed-animation", true)) {
            findBedPairs();
            if (getConfig().getBoolean("group-cuddles", true)) growBedGroups();
        }
    }

    private static Location between(Scene s, double height) {
        Vector3f c = new Vector3f(s.actors[0].feet).add(s.actors[1].feet).mul(0.5f);
        return new Location(s.actors[0].player.getWorld(), c.x, c.y + height, c.z);
    }

    private void effects(Scene s) {
        World w = s.actors[0].player.getWorld();
        var random = ThreadLocalRandom.current();
        switch (s.kind) {
            case DAP -> {
                if (s.age == Anims.DAP_MOMENT) {
                    Location hands = between(s, 1.3);
                    if (s.bigDap) {                 // the mega clap: all noise and air, no damage
                        w.spawnParticle(Particle.EXPLOSION, hands, 3, 0.3, 0.2, 0.3, 0);
                        w.spawnParticle(Particle.SONIC_BOOM, hands, 1);
                        for (int k = 0; k < 40; k++) {
                            double ang = k * Math.PI / 20;
                            w.spawnParticle(Particle.CLOUD, hands, 0, Math.cos(ang), 0, Math.sin(ang), 0.6);
                        }
                        w.playSound(hands, Sound.ENTITY_GENERIC_EXPLODE, 1.6f, 1.3f);
                        w.playSound(hands, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.6f, 1f);
                        w.playSound(hands, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 2f, 0.8f);
                    }
                    w.spawnParticle(Particle.CRIT, hands, 14, 0.12, 0.12, 0.12, 0.25);
                    w.playSound(hands, Sound.ENTITY_PLAYER_ATTACK_WEAK, 1f, 1.4f);
                    w.playSound(hands, Sound.BLOCK_WOOL_HIT, 1f, 1.6f);
                }
                if (s.age == 55 || s.age == 62) w.playSound(between(s, 1.3), Sound.BLOCK_WOOL_HIT, 0.7f, 0.9f);
            }
            case PET, LAP -> {
                if (s.age > 36 && s.age % 30 == 0)
                    w.spawnParticle(Particle.HEART, between(s, s.kind == Kind.PET ? 2.1 : 1.8), 1, 0.2, 0.1, 0.2, 0);
                // the one being petted picks their noise
                if (s.actors[1].player.getPersistentDataContainer().has(puppyKey)) {
                    if (s.age > 36 && s.age % 30 == 10)
                        w.playSound(between(s, 1.4), "minecraft:entity.wolf.pant", 0.8f, 1.35f);
                    if (s.age > 36 && s.age % 110 == 40)
                        w.playSound(between(s, 1.4), "minecraft:entity.wolf.ambient", 0.4f, 1.6f);
                } else if (s.age > 36 && s.age % 60 == 0) {
                    w.playSound(between(s, 1.4), Sound.ENTITY_CAT_PURR, 0.45f, 1.4f);
                }
            }
            case KISS -> {
                Location lips = between(s, 1.65);
                if (s.age < 40 && s.age % 3 == 0) {
                    double a = s.age * 0.35;
                    var dust = new Particle.DustTransition(Color.fromRGB(255, 105, 180), Color.fromRGB(255, 200, 225), 1.0f);
                    for (double o : new double[]{0, Math.PI})
                        w.spawnParticle(Particle.DUST_COLOR_TRANSITION,
                                lips.clone().add(Math.cos(a + o) * 0.9, -0.9 + s.age * 0.025, Math.sin(a + o) * 0.9),
                                1, 0, 0, 0, 0, dust);
                }
                if (s.age == Anims.KISS_MOMENT) kissMoment(s, lips, false);
                if (s.age > Anims.KISS_MOMENT && s.age < 90 && s.age % 7 == 0)
                    w.spawnParticle(Particle.HEART, lips.clone().add(0, 0.5, 0), 1, 0.25, 0.15, 0.25, 0);
            }
            case DEEP -> {
                Location lips = between(s, 1.5);
                if (s.age == Anims.DEEP_MOMENT) kissMoment(s, lips, true);
                if (s.age > Anims.DEEP_MOMENT && s.age < 120 && s.age % 5 == 0)
                    w.spawnParticle(Particle.HEART, lips.clone().add(0, 0.5, 0), 2, 0.35, 0.2, 0.35, 0);
            }
            case SOFA, HUG, BED -> {
                double h = s.kind == Kind.BED ? 1.1 : s.kind == Kind.HUG ? 2.1 : 1.8;
                boolean theirHearts = s.kind == Kind.BED && getServer().getPluginManager().isPluginEnabled("CuddleBeds");
                if (s.age % 30 == 0 && !theirHearts) w.spawnParticle(Particle.HEART, between(s, h), 1, 0.25, 0.15, 0.25, 0);
                if (s.kind == Kind.SOFA && (s.style.equals("smooch") && s.age % 90 == 30
                        || s.style.equals("deep") && s.age == 36)) {
                    w.spawnParticle(Particle.HEART, between(s, h - 0.2), 4, 0.2, 0.15, 0.2, 0);
                    w.playSound(between(s, 1.4), Sound.ENTITY_CHICKEN_EGG, 0.5f, 1.9f);
                }
                if (s.style.equals("nuzzle") && s.age % 70 == 0)
                    w.playSound(between(s, 1.4), Sound.ENTITY_CAT_PURR, 0.35f, 1.4f + random.nextFloat() * 0.2f);
            }
        }
    }

    private void kissMoment(Scene s, Location lips, boolean deep) {
        World w = lips.getWorld();
        w.spawnParticle(Particle.HEART, lips.clone().add(0, 0.3, 0), 12, 0.45, 0.35, 0.45, 0.1);
        w.spawnParticle(Particle.END_ROD, lips, 14, 0.25, 0.25, 0.25, 0.04);
        w.playSound(lips, Sound.ENTITY_CHICKEN_EGG, 0.8f, 1.9f);
        w.playSound(lips, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 2f);
        w.playSound(lips, Sound.ENTITY_CAT_PURREOW, 0.8f, 1.6f);
        Player a = s.actors[0].player, b = s.actors[1].player;
        var times = Title.Times.times(java.time.Duration.ofMillis(250), java.time.Duration.ofMillis(1500),
                java.time.Duration.ofMillis(600));
        a.showTitle(Title.title(Component.empty(), Component.text((deep ? "You deep kissed " : "You kissed ") + b.getName(), NamedTextColor.LIGHT_PURPLE), times));
        b.showTitle(Title.title(Component.empty(), Component.text(a.getName() + (deep ? " deep kissed you" : " kissed you"), NamedTextColor.LIGHT_PURPLE), times));
        msg(b, "Don't want these? /kiss block " + a.getName(), NamedTextColor.GRAY);
    }

    // ------------------------------------------------------------ beds

    private void findBedPairs() {
        List<Player> sleepers = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.isSleeping() && !inScene.containsKey(p.getUniqueId()) && !p.isInvisible()
                    && !p.hasPotionEffect(PotionEffectType.INVISIBILITY)) sleepers.add(p);
        for (int i = 0; i < sleepers.size(); i++) {
            for (int j = i + 1; j < sleepers.size(); j++) {
                Player a = sleepers.get(i), b = sleepers.get(j);
                if (inScene.containsKey(a.getUniqueId()) || inScene.containsKey(b.getUniqueId())
                        || !a.getWorld().equals(b.getWorld()) || blocked(a, b)) continue;
                double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
                if (dx * dx + dz * dz > 0.8 || Math.abs(a.getY() - b.getY()) > 0.6) continue;
                bedScene(a, b);
            }
        }
    }

    private void bedScene(Player a, Player b) {
        Block block = a.getLocation().getBlock();
        if (!(block.getBlockData() instanceof Bed bed)) return;
        if (bed.getPart() == Bed.Part.FOOT) block = block.getRelative(bed.getFacing());
        BlockFace head = bed.getFacing();
        float yaw = yawOf(head.getOppositeFace());
        double rad = Math.toRadians(yaw);
        Vector3f right = new Vector3f((float) -Math.cos(rad), 0, (float) -Math.sin(rad));
        Scene s = new Scene();
        s.kind = Kind.BED;
        Player[] players = {a, b};
        int side = new Vector3f((float) (b.getX() - a.getX()), 0, (float) (b.getZ() - a.getZ())).dot(right) >= 0 ? 1 : -1;
        for (int i = 0; i < 2; i++) {
            Actor actor = s.actors[i];
            actor.player = players[i];
            actor.side = side;
            actor.yaw = i == 0 ? yaw : yaw + 180;           // the one on top faces down, head the same way
            actor.feet = new Vector3f(block.getX() + 0.5f - head.getModX() * 0.45f, block.getY() + 0.69f,
                    block.getZ() + 0.5f - head.getModZ() * 0.45f);
        }
        s.actors[1].role = 1;
        if (getConfig().getBoolean("wall-cuddles", true)
                && block.getRelative(head).getRelative(BlockFace.UP).getType().isSolid()) {
            int rx = Math.round(right.x), rz = Math.round(right.z);
            boolean onRight = sameBed(block.getRelative(rx, 0, rz), head);
            boolean onLeft = sameBed(block.getRelative(-rx, 0, -rz), head);
            s.wallSide = !onRight && onLeft ? -1 : 1;
            s.wide = onRight || onLeft;
            s.wallSeat = new Vector3f(s.actors[0].feet);
            // at the end of a row of three, sit in the middle bed so there's room on both sides
            if (onRight != onLeft) {
                int dir = onRight ? 1 : -1;
                if (sameBed(block.getRelative(rx * 2 * dir, 0, rz * 2 * dir), head)
                        && block.getRelative(rx * dir, 0, rz * dir).getRelative(head).getRelative(BlockFace.UP)
                        .getType().isSolid()) {
                    s.wallSeat.add(rx * dir, 0, rz * dir);
                    s.wallSide = 1;
                }
            }
        }
        launch(s);
    }

    private static boolean sameBed(Block b, BlockFace head) {
        return b.getBlockData() instanceof Bed other && other.getFacing() == head && other.getPart() == Bed.Part.HEAD;
    }

    // ------------------------------------------------------------ bed groups

    private static final int MAX_GROUP = 6;

    /** Lets sleepers in beds next to a couple join in, up to six people. */
    private void growBedGroups() {
        for (Scene s : new ArrayList<>(scenes)) {
            if (s.kind != Kind.BED || !scenes.contains(s)) continue;
            // two passes: the bed right next door first, then the one beyond it
            for (int distance = 1; distance <= 2; distance++) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (s.actors.length >= MAX_GROUP) break;
                    Scene other = inScene.get(p.getUniqueId());
                    if (other == s || Math.abs(bedOffset(s, p)) != distance) continue;
                    if (other == null) {
                        if (!p.isInvisible() && !p.hasPotionEffect(PotionEffectType.INVISIBILITY)) join(s, p);
                    } else if (other.kind == Kind.BED && other.actors.length == 2 && s.actors.length <= MAX_GROUP - 2
                            && welcome(s, other.actors[0].player) && welcome(s, other.actors[1].player)
                            && canReach(s, bedOffset(s, p))) {
                        // a second couple next door: both of them move over
                        Player a = other.actors[0].player, b = other.actors[1].player;
                        end(other);
                        join(s, a);
                        join(s, b);
                    }
                }
            }
        }
    }

    /** The head half of the bed someone is sleeping in, or null. */
    private static Block headOfBed(Player p) {
        if (!p.isSleeping()) return null;
        Block block = p.getLocation().getBlock();
        if (!(block.getBlockData() instanceof Bed bed)) return null;
        return bed.getPart() == Bed.Part.FOOT ? block.getRelative(bed.getFacing()) : block;
    }

    /** Beds between p and the couple: + if the couple is on p's right, - on p's left, 0 if not side by side. */
    private static int bedOffset(Scene s, Player p) {
        Block couple = headOfBed(s.actors[0].player), mine = headOfBed(p);
        if (couple == null || mine == null || !couple.getWorld().equals(mine.getWorld())
                || couple.getY() != mine.getY()) return 0;
        BlockFace head = ((Bed) couple.getBlockData()).getFacing();
        if (((Bed) mine.getBlockData()).getFacing() != head) return 0;
        int dx = couple.getX() - mine.getX(), dz = couple.getZ() - mine.getZ();
        if (dx * head.getModX() + dz * head.getModZ() != 0) return 0;
        // lying feet-first away from the headboard, this is the sleeper's right hand side
        return dx * head.getModZ() - dz * head.getModX();
    }

    private boolean welcome(Scene s, Player p) {
        for (Actor a : s.actors) if (blocked(a.player, p)) return false;
        return true;
    }

    /** How many joiners lie in that column (positive = the couple's right). */
    private static int inColumn(Scene s, int column) {
        int n = 0;
        for (int i = 2; i < s.actors.length; i++) if (s.actors[i].column == column) n++;
        return n;
    }

    /** No gaps: the bed beyond next door only counts if someone is cuddled in between. */
    private static boolean canReach(Scene s, int offset) {
        return Math.abs(offset) == 1 || inColumn(s, -Integer.signum(offset)) > 0;
    }

    private void join(Scene s, Player p) {
        int offset = bedOffset(s, p);
        if (offset == 0 || s.actors.length >= MAX_GROUP || !welcome(s, p) || !canReach(s, offset)) return;
        // offset is where the couple is seen from p, so p's column is the other way round
        int column = -offset;
        if (s.wallSide == 0 && inColumn(s, column) >= 2) return;
        Block block = headOfBed(p);
        BlockFace head = ((Bed) block.getBlockData()).getFacing();
        Actor actor = new Actor();
        actor.player = p;
        actor.column = column;
        actor.level = inColumn(s, column);
        actor.joined = s.age;
        actor.role = 2;                     // lowest free place in a wall pile
        for (boolean taken = true; taken; ) {
            taken = false;
            for (Actor other : s.actors) taken |= other.role == actor.role;
            if (taken) actor.role++;
        }
        actor.yaw = yawOf(head.getOppositeFace());
        actor.feet = new Vector3f(block.getX() + 0.5f - head.getModX() * 0.45f, block.getY() + 0.69f,
                block.getZ() + 0.5f - head.getModZ() * 0.45f);
        attach(s, actor, between(s, 1.2));
        s.actors = Arrays.copyOf(s.actors, s.actors.length + 1);
        s.actors[s.actors.length - 1] = actor;
        render(s);
        hide(p);
    }

    // ------------------------------------------------------------ cleanup

    private void endFor(Entity e) {
        Scene s = inScene.get(e.getUniqueId());
        if (s != null && e instanceof Player p) leave(s, p);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) { endFor(e.getEntity()); }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Scene s = inScene.get(e.getPlayer().getUniqueId());
        // bed and seat plugins nudge players around; only a real trip ends the scene
        if (s != null && (e.getTo().getWorld() != e.getFrom().getWorld() || e.getTo().distanceSquared(e.getFrom()) > 1))
            leave(s, e.getPlayer());
    }

    @EventHandler
    public void onAttack(org.bukkit.event.entity.EntityDamageByEntityEvent e) { endFor(e.getDamager()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        endFor(e.getPlayer());
        if (e.getPlayer().getVehicle() != null && seats.contains(e.getPlayer().getVehicle())) {
            Entity seat = e.getPlayer().getVehicle();
            seat.removePassenger(e.getPlayer());
            seats.remove(seat);
            seat.remove();
        }
        requests.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        // in case the server stopped uncleanly mid-cuddle
        var data = e.getPlayer().getPersistentDataContainer();
        if (data.has(hiddenKey)) {
            e.getPlayer().setInvisible(false);
            data.remove(hiddenKey);
        }
        unlock(e.getPlayer());
    }
}
