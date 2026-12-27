package dev.holostats.preset;
import com.github.retrooper.packetevents.util.Vector3d;
import dev.holostats.config.ConfigManager;
import dev.holostats.packet.PacketDisplayEngine;
import dev.holostats.packet.PacketInputListener;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.CustomItemResolver;
import dev.holostats.util.Math3D;
import dev.holostats.util.SkinService;
import dev.holostats.util.TextProcessor;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
public final class SessionManager {
    private final ConfigManager config;
    private final PresetManager presetManager;
    private final PacketDisplayEngine display;
    private final TextProcessor text;
    private final SkinService skins;
    private final CustomItemResolver items;
    private final TaskScheduler scheduler;
    private final Map<UUID, HologramSession> activeSessions = new ConcurrentHashMap<>();
    private final Map<UUID, Long> cooldownUntilMs = new ConcurrentHashMap<>();
    public SessionManager(
            ConfigManager config,
            PresetManager presetManager,
            PacketDisplayEngine display,
            TextProcessor text,
            SkinService skins,
            CustomItemResolver items,
            TaskScheduler scheduler
    ) {
        this.config = config;
        this.presetManager = presetManager;
        this.display = display;
        this.text = text;
        this.skins = skins;
        this.items = items;
        this.scheduler = scheduler;
    }

    public boolean openInFrontOfViewer(Player viewer, OfflinePlayer target, String presetId, boolean ignoreCooldown) {
        if (viewer == null || !viewer.isOnline()) return false;
        if (config.getDisabledWorlds().contains(viewer.getWorld().getName())) {
            config.sendMessage(viewer, "disabled-world");
            return false;
        }
        if (!ignoreCooldown && !viewer.hasPermission("holostats.bypass.cooldown")) {
            long now = System.currentTimeMillis();
            Long until = cooldownUntilMs.get(viewer.getUniqueId());
            if (until != null && until > now) {
                long remSec = Math.max(1L, (until - now + 999L) / 1000L);
                config.sendMessage(viewer, "cooldown", "%seconds%", String.valueOf(remSec));
                return false;
            }
            if (config.getCommandCooldownSeconds() > 0) {
                cooldownUntilMs.put(viewer.getUniqueId(), now + config.getCommandCooldownSeconds() * 1000L);
            }
        }

        PresetModel.Preset preset = presetManager.get(presetId != null ? presetId : config.getDefaultPreset());
        if (preset == null) {
            config.sendMessage(viewer, "preset-not-found", "%preset%", String.valueOf(presetId));
            return false;
        }
        if (!preset.allowEveryone() && !viewer.hasPermission("holostats.preset." + preset.id())) {
            config.sendMessage(viewer, "preset-no-permission", "%preset%", preset.id());
            return false;
        }

        Math3D.Frame anchor = computeFrontAnchor(viewer, config.getSpawnDistance(), config.getSpawnHeightOffset(), config.isLockPitch());
        spawnSession(viewer, target != null ? target : viewer, preset, viewer.getWorld(), anchor);
        return true;
    }

    public boolean openAtFixedPose(Player viewer, OfflinePlayer target, String presetId, Location fixedAnchor) {
        if (viewer == null || !viewer.isOnline() || fixedAnchor == null || fixedAnchor.getWorld() == null) return false;
        if (!fixedAnchor.getWorld().equals(viewer.getWorld())) {
            return openInFrontOfViewer(viewer, target, presetId, true);
        }
        PresetModel.Preset preset = presetManager.get(presetId != null ? presetId : config.getDefaultPreset());
        if (preset == null) return false;
        Math3D.Frame frame = Math3D.Frame.of(fixedAnchor, fixedAnchor.getYaw(), fixedAnchor.getPitch(), 1.0f);
        spawnSession(viewer, target != null ? target : viewer, preset, fixedAnchor.getWorld(), frame);
        return true;
    }

    private void spawnSession(Player viewer, OfflinePlayer target, PresetModel.Preset preset,
                              org.bukkit.World world, Math3D.Frame frame) {
        closeImmediate(viewer.getUniqueId());
        HologramSession session = new HologramSession(
                viewer, target, preset, world, frame,
                true, false,
                config, display, text, skins, items, scheduler,
                nextPreset -> openInFrontOfViewer(viewer, target, nextPreset, true),
                () -> activeSessions.remove(viewer.getUniqueId())
        );
        activeSessions.put(viewer.getUniqueId(), session);
        session.spawn();
    }

    public static Math3D.Frame computeFrontAnchor(Player viewer, double distance, double heightOffset, boolean lockPitch) {
        Location loc = viewer.getLocation();
        float yaw = loc.getYaw();
        float pitch = lockPitch ? 0.0f : loc.getPitch();
        double yawRad = Math.toRadians(yaw);
        Vector horizForward = new Vector(-Math.sin(yawRad), 0.0, Math.cos(yawRad)).normalize();
        double ax = loc.getX() + horizForward.getX() * distance;
        double ay = loc.getY() + heightOffset;
        double az = loc.getZ() + horizForward.getZ() * distance;
        float holoYaw = Math3D.faceViewerYaw(yaw);
        return Math3D.Frame.of(new Vector3d(ax, ay, az), holoYaw, pitch, 1.0f);
    }

    public HologramSession getSession(UUID viewerId) {
        return activeSessions.get(viewerId);
    }

    public boolean hasSession(UUID viewerId) {
        return activeSessions.containsKey(viewerId);
    }

    public boolean closeAnimated(Player viewer) {
        HologramSession s = activeSessions.get(viewer.getUniqueId());
        if (s == null) return false;
        s.closeAnimated();
        return true;
    }

    public void closeImmediate(UUID viewerId) {
        HologramSession s = activeSessions.remove(viewerId);
        if (s != null) {
            s.destroy();
        }
    }

    public void closeAll() {
        for (HologramSession s : activeSessions.values()) {
            s.destroy();
        }
        activeSessions.clear();
    }

    public void tick(int deltaTicks) {
        double maxDistSq = config.getAutoCloseDistance() * config.getAutoCloseDistance();
        for (var entry : activeSessions.entrySet()) {
            HologramSession session = entry.getValue();
            Player viewer = session.getViewer();
            if (!viewer.isOnline() || !viewer.getWorld().equals(session.getWorld())) {
                closeImmediate(entry.getKey());
                continue;
            }
            Location loc = viewer.getLocation();
            Vector3d o = session.getAnchorFrame().origin();
            double dx = loc.getX() - o.x;
            double dy = loc.getY() - o.y;
            double dz = loc.getZ() - o.z;
            if ((dx * dx + dy * dy + dz * dz) > maxDistSq) {
                session.closeAnimated();
                config.sendMessage(viewer, "stats-closed");
                continue;
            }
            session.tick(deltaTicks);
        }
    }

    public boolean handleClick(Player viewer, PacketInputListener.ClickButton button) {
        HologramSession session = activeSessions.get(viewer.getUniqueId());
        return session != null && session.handleClick(button);
    }

    public void onPlayerQuit(UUID uuid) {
        closeImmediate(uuid);
        cooldownUntilMs.remove(uuid);
    }
}
