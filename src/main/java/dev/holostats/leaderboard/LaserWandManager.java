package dev.holostats.leaderboard;

import com.github.retrooper.packetevents.util.Vector3d;
import dev.holostats.config.ConfigManager;
import dev.holostats.util.ColorUtil;
import dev.holostats.util.Math3D;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LaserWandManager implements Listener {

    public enum WandMode {
        DRAG("Drag", "Lock/Unlock Crosshair", "Push/Pull"),
        ROTATE("Rotated", "Rotate +15°", "Rotate -15°"),
        SCALE("Scaled", "Zoom In", "Zoom Out"),
        MOVE_FB("Moved F/B", "Forward +0.25", "Back -0.25"),
        MOVE_UD("Moved U/D", "Up +0.25", "Down -0.25");

        final String actionVerb;
        final String rightLabel;
        final String leftLabel;

        WandMode(String actionVerb, String rightLabel, String leftLabel) {
            this.actionVerb = actionVerb;
            this.rightLabel = rightLabel;
            this.leftLabel = leftLabel;
        }

        WandMode next(int delta) {
            WandMode[] all = values();
            return all[Math.floorMod(ordinal() + delta, all.length)];
        }
    }

    private static final class WandSession {
        String displayId;
        WandMode mode = WandMode.DRAG;
        boolean dragging = false;
        double dragDistance = 4.2;
    }

    private final Plugin plugin;
    private final ConfigManager config;
    private final LeaderboardManager manager;
    private final LeaderboardDisplayRenderer renderer;
    private final NamespacedKey wandKey;

    private final Map<UUID, WandSession> sessions = new ConcurrentHashMap<>();

    public LaserWandManager(Plugin plugin, ConfigManager config, LeaderboardManager manager, LeaderboardDisplayRenderer renderer) {
        this.plugin = plugin;
        this.config = config;
        this.manager = manager;
        this.renderer = renderer;
        this.wandKey = new NamespacedKey(plugin, "lb_wand_display");
    }

    public ItemStack giveWand(Player player, String displayId) {
        ItemStack rod = new ItemStack(Material.BLAZE_ROD);
        ItemMeta meta = rod.getItemMeta();
        if (meta != null) {
            meta.displayName(ColorUtil.parseMiniAndLegacy("<#E62228><bold>✦ HoloStats 3D Wand</bold></#E62228> <#AAAAAA>(" + displayId + ")</#AAAAAA>"));
            meta.lore(List.of(
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>Sneak + Scroll: <white>Cycle Mode (DRAG/ROTATE/SCALE/FB/UD)</white>"),
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>Right / Left Click: <white>Apply Transform (+ / -)</white>"),
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>Sneak + Right Click (DRAG): <white>Lock & Drag in 3D</white>"),
                    ColorUtil.parseMiniAndLegacy("<#AAAAAA>Drop (Q): <white>Snap Yaw to 45° & Pitch 0°</white>")
            ));
            meta.setEnchantmentGlintOverride(true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(wandKey, PersistentDataType.STRING, displayId.toLowerCase(Locale.ROOT));
            rod.setItemMeta(meta);
        }
        player.getInventory().addItem(rod);
        WandSession s = sessions.computeIfAbsent(player.getUniqueId(), k -> new WandSession());
        s.displayId = displayId.toLowerCase(Locale.ROOT);
        s.dragging = false;
        return rod;
    }

    public String getWandDisplayId(ItemStack item) {
        if (item == null || item.getType() != Material.BLAZE_ROD || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(wandKey, PersistentDataType.STRING);
    }

    public void tick() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            String dispId = getWandDisplayId(player.getInventory().getItemInMainHand());
            if (dispId == null) continue;

            LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
            if (def == null) continue;
            if (!player.getWorld().getName().equals(def.world())) continue;

            WandSession s = sessions.computeIfAbsent(player.getUniqueId(), k -> new WandSession());
            s.displayId = def.id();

            if (s.dragging && s.mode == WandMode.DRAG) {
                Location eye = player.getEyeLocation();
                Vector target = eye.toVector().add(eye.getDirection().normalize().multiply(s.dragDistance));
                def.setPosition(player.getWorld().getName(), target.getX(), target.getY(), target.getZ());
                def.setAngles(Math3D.faceViewerYaw(player.getLocation().getYaw()), 0.0f);
                renderer.forceRefreshDisplay(def.id());
            }

            renderWandParticles(player, def);
            sendHud(player, def, s);
        }
    }

    private void renderWandParticles(Player player, LeaderboardModel.DisplayDefinition def) {
        Math3D.Frame frame = Math3D.Frame.of(new Vector3d(def.x(), def.y(), def.z()), def.yaw(), def.pitch(), def.scale());
        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();

        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0)).normalize();
        Vector hand = eye.toVector().add(right.multiply(0.28)).add(new Vector(0, -0.22, 0)).add(dir.clone().multiply(0.45));

        Vector hit = Math3D.rayPlaneHit(eye.toVector(), dir, frame.origin(), frame.forward(), 18.0);
        Vector end = hit != null ? hit : new Vector(def.x(), def.y(), def.z());

        Particle.DustOptions redBeam = new Particle.DustOptions(Color.fromRGB(230, 34, 40), 0.75f);
        double dist = hand.distance(end);
        int steps = Math.max(6, Math.min(48, (int) (dist * 4.5)));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            double px = hand.getX() + (end.getX() - hand.getX()) * t;
            double py = hand.getY() + (end.getY() - hand.getY()) * t;
            double pz = hand.getZ() + (end.getZ() - hand.getZ()) * t;
            player.spawnParticle(Particle.DUST, px, py, pz, 1, 0, 0, 0, 0, redBeam);
        }

        Particle.DustOptions reticle = new Particle.DustOptions(Color.fromRGB(210, 255, 70), 1.25f);
        player.spawnParticle(Particle.DUST, end.getX(), end.getY(), end.getZ(), 2, 0, 0, 0, 0, reticle);

        Particle.DustOptions cyan = new Particle.DustOptions(Color.fromRGB(85, 255, 255), 0.70f);
        double hw = 1.50;
        double hh = 1.65;
        for (int i = 0; i <= 8; i++) {
            double u = -hw + (2.0 * hw * i / 8.0);
            spawnCorner(player, frame.toWorld(u, hh, 0.03), cyan);
            spawnCorner(player, frame.toWorld(u, -hh, 0.03), cyan);
        }
        for (int i = 1; i < 8; i++) {
            double v = -hh + (2.0 * hh * i / 8.0);
            spawnCorner(player, frame.toWorld(-hw, v, 0.03), cyan);
            spawnCorner(player, frame.toWorld(hw, v, 0.03), cyan);
        }
    }

    private static void spawnCorner(Player p, Vector3d wp, Particle.DustOptions dust) {
        p.spawnParticle(Particle.DUST, wp.x, wp.y, wp.z, 1, 0, 0, 0, 0, dust);
    }

    private void sendHud(Player player, LeaderboardModel.DisplayDefinition def, WandSession s) {
        String valueStr = switch (s.mode) {
            case DRAG -> s.dragging ? String.format(Locale.US, "LOCKED (%.1fm)", s.dragDistance) : "READY";
            case ROTATE -> String.format(Locale.US, "%.0f° / %.0f°", def.yaw(), def.pitch());
            case SCALE -> String.format(Locale.US, "%.2fx", def.scale());
            case MOVE_FB -> String.format(Locale.US, "%.2f, %.2f", def.x(), def.z());
            case MOVE_UD -> String.format(Locale.US, "Y=%.2f", def.y());
        };
        Component hud = ColorUtil.parseMiniAndLegacy(
                "<#D580FF>" + s.mode.actionVerb + "</#D580FF> "
                        + "<white>" + def.id() + "</white> <#777777>»</#777777> "
                        + "<#FFFF55><bold>" + valueStr + "</bold></#FFFF55> "
                        + "<#AAAAAA>(Right-Click: " + s.mode.rightLabel + " | Left-Click: " + s.mode.leftLabel + ")</#AAAAAA>"
        );
        player.sendActionBar(hud);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onItemHeld(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        if (!player.isSneaking()) return;
        ItemStack prev = player.getInventory().getItem(event.getPreviousSlot());
        String dispId = getWandDisplayId(prev);
        if (dispId == null) return;

        event.setCancelled(true);
        WandSession s = sessions.computeIfAbsent(player.getUniqueId(), k -> new WandSession());
        s.displayId = dispId;
        int diff = event.getNewSlot() - event.getPreviousSlot();
        if (diff > 4) diff -= 9;
        if (diff < -4) diff += 9;

        if (s.dragging && s.mode == WandMode.DRAG) {
            s.dragDistance = Math.max(1.5, Math.min(12.0, s.dragDistance + (diff > 0 ? -0.35 : 0.35)));
        } else {
            s.mode = s.mode.next(diff > 0 ? 1 : -1);
            s.dragging = false;
        }
        config.playSound(player, "hover");
        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def != null) sendHud(player, def, s);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        String dispId = getWandDisplayId(player.getInventory().getItemInMainHand());
        if (dispId == null) return;

        Action action = event.getAction();
        boolean isRight = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean isLeft = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;
        if (!isRight && !isLeft) return;

        event.setCancelled(true);
        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def == null) return;
        WandSession s = sessions.computeIfAbsent(player.getUniqueId(), k -> new WandSession());
        s.displayId = def.id();

        Math3D.Frame f = Math3D.Frame.of(new Vector3d(def.x(), def.y(), def.z()), def.yaw(), def.pitch(), def.scale());
        switch (s.mode) {
            case DRAG -> {
                if (isRight && player.isSneaking()) {
                    s.dragging = !s.dragging;
                    if (s.dragging) {
                        double d = player.getEyeLocation().toVector().distance(new Vector(def.x(), def.y(), def.z()));
                        s.dragDistance = Math.max(1.8, Math.min(12.0, d));
                    }
                } else {
                    double step = isRight ? 0.25 : -0.25;
                    Vector move = f.forward().clone().multiply(step);
                    def.setPosition(def.world(), def.x() + move.getX(), def.y() + move.getY(), def.z() + move.getZ());
                }
            }
            case ROTATE -> {
                float delta = isRight ? 15.0f : -15.0f;
                def.setAngles(Math3D.normalizeYaw(def.yaw() + delta), def.pitch());
            }
            case SCALE -> {
                float delta = isRight ? 0.05f : -0.05f;
                def.setScale(def.scale() + delta);
            }
            case MOVE_FB -> {
                double step = isRight ? 0.25 : -0.25;
                Vector move = f.forward().clone().multiply(step);
                def.setPosition(def.world(), def.x() + move.getX(), def.y() + move.getY(), def.z() + move.getZ());
            }
            case MOVE_UD -> {
                double step = isRight ? 0.25 : -0.25;
                def.setPosition(def.world(), def.x(), def.y() + step, def.z());
            }
        }

        config.playSound(player, "select-category");
        renderer.forceRefreshDisplay(def.id());
        sendHud(player, def, s);
        try {
            manager.saveDisplaysToDisk();
        } catch (IOException ignored) {
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        String dispId = getWandDisplayId(event.getItemDrop().getItemStack());
        if (dispId == null) return;
        event.setCancelled(true);

        LeaderboardModel.DisplayDefinition def = manager.getOrDefaultDisplay(dispId);
        if (def == null) return;
        def.setAngles(Math3D.snapAngle45(def.yaw()), 0.0f);
        WandSession s = sessions.computeIfAbsent(player.getUniqueId(), k -> new WandSession());
        s.dragging = false;

        config.playSound(player, "button-click");
        renderer.forceRefreshDisplay(def.id());
        sendHud(player, def, s);
        try {
            manager.saveDisplaysToDisk();
        } catch (IOException ignored) {
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }
}
