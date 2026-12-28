package me.snuggle;

import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.profile.PlayerTextures;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A posable copy of one player, made of item displays. */
public final class Puppet {
    private final ItemDisplay[] parts = new ItemDisplay[Rig.Part.values().length];
    private final Vector3f anchor;
    private boolean first = true;
    // legs are never smoothed by the client, so they're held back here to stay in step with the rest
    private final java.util.ArrayDeque<Rig.Joint[]> history = new java.util.ArrayDeque<>();

    public Puppet(Plugin plugin, Player owner, Location anchor, boolean hideOwnHead) {
        this.anchor = new Vector3f((float) anchor.getX(), (float) anchor.getY(), (float) anchor.getZ());
        Location at = new Location(anchor.getWorld(), anchor.getX(), anchor.getY(), anchor.getZ(), 0, 0);
        boolean slim = owner.getPlayerProfile().getTextures().getSkinModel() == PlayerTextures.SkinModel.SLIM;
        int light = Math.max(5, at.getBlock().getLightFromBlocks());
        int sky = at.getBlock().getLightFromSky();
        for (Rig.Part part : Rig.Part.values()) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setPlayerProfile(owner.getPlayerProfile());
            meta.setItemModel(new NamespacedKey("animated_java", "blueprint/player_display/" + part.model));
            if (slim) {
                var cmd = meta.getCustomModelDataComponent();
                cmd.setStrings(List.of("slim"));
                meta.setCustomModelDataComponent(cmd);
            }
            head.setItemMeta(meta);
            parts[part.ordinal()] = at.getWorld().spawn(at, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(head);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.THIRDPERSON_RIGHTHAND);
                d.setViewRange(0.6f);
                d.setBrightness(new Display.Brightness(light, sky));
                d.setVisibleByDefault(false);      // shown once it has its first pose
            });
        }
        if (hideOwnHead) owner.hideEntity(plugin, parts[Rig.Part.HEAD.ordinal()]);
        this.plugin = plugin;
        this.hideHeadFrom = hideOwnHead ? owner : null;
    }

    private final Plugin plugin;
    private final Player hideHeadFrom;

    public void pose(Pose pose, Vector3f feet, float yaw, int interpolation) {
        Rig.Joint[] joints = Rig.solve(pose, feet, yaw);
        // a client blending over N ticks trails the server by about N - 1
        history.addLast(joints);
        while (history.size() > Math.max(1, interpolation)) history.removeFirst();
        Rig.Joint[] delayed = history.peekFirst();
        for (Rig.Part part : Rig.Part.values()) {
            ItemDisplay d = parts[part.ordinal()];
            if (!d.isValid()) continue;
            boolean leg = part == Rig.Part.RIGHT_LEG || part == Rig.Part.LEFT_LEG;
            Rig.Joint j = (leg ? delayed : joints)[part.ordinal()];
            Vector3f t = new Vector3f(j.pos()).sub(anchor);
            t.y += part.offset;
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(first || leg ? 0 : interpolation);
            d.setTransformation(new Transformation(t, j.rot(), new Vector3f(1, 1, 1), new Quaternionf()));
            if (first) {
                d.setVisibleByDefault(true);
                if (part == Rig.Part.HEAD && hideHeadFrom != null) hideHeadFrom.hideEntity(plugin, d);
            }
        }
        first = false;
    }

    /** Makes every part a passenger, so it follows that entity smoothly. */
    public void mount(org.bukkit.entity.Entity vehicle) {
        for (ItemDisplay d : parts) if (d != null) vehicle.addPassenger(d);
    }

    public void remove() {
        for (ItemDisplay d : parts) if (d != null) d.remove();
    }
}
