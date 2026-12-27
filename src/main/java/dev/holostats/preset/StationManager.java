package dev.holostats.preset;
import com.github.retrooper.packetevents.util.Vector3d;
import dev.holostats.config.ConfigManager;
import dev.holostats.config.YamlStorage;
import dev.holostats.packet.PacketDisplayEngine;
import dev.holostats.packet.PacketInputListener;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.CustomItemResolver;
import dev.holostats.util.Math3D;
import dev.holostats.util.SkinService;
import dev.holostats.util.TextProcessor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
public final class StationManager {
    public record StationDef(
            String id,
            String worldName,
            double x,
            double y,
            double z,
            float yaw,
            String presetId,
            String targetSpec
    ) {}

    private final Plugin plugin;
    private final YamlStorage storage;
    private final ConfigManager config;
    private final PresetManager presetManager;
    private final PacketDisplayEngine display;
    private final TextProcessor text;
    private final SkinService skins;
    private final CustomItemResolver items;
    private final TaskScheduler scheduler;

    private final Map<String, StationDef> stations = new LinkedHashMap<>();

    private final Map<String, Map<UUID, HologramSession>> activeViews = new ConcurrentHashMap<>();
    private final Map<String, String> resolvedDynamicNames = new ConcurrentHashMap<>();
    private long lastTargetRefreshMs = 0L;

    public StationManager(
            Plugin plugin,
            YamlStorage storage,
            ConfigManager config,
            PresetManager presetManager,
            PacketDisplayEngine display,
            TextProcessor text,
            SkinService skins,
            CustomItemResolver items,
            TaskScheduler scheduler
    ) {
        this.plugin = plugin;
        this.storage = storage;
        this.config = config;
        this.presetManager = presetManager;
        this.display = display;
        this.text = text;
        this.skins = skins;
        this.items = items;
        this.scheduler = scheduler;
    }

    public File getFile() {
        return new File(plugin.getDataFolder(), "stations.yml");
    }

    public void reload() {
        despawnAll();
        stations.clear();
        YamlConfiguration cfg = storage.loadCommentPreserving(getFile());
        ConfigurationSection sec = cfg.getConfigurationSection("stations");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(id);
                if (s == null) continue;
                stations.put(id.toLowerCase(Locale.ROOT), new StationDef(
                        id,
                        s.getString("world", "world"),
                        s.getDouble("x", 0.5),
                        s.getDouble("y", 65.0),
                        s.getDouble("z", 0.5),
                        (float) s.getDouble("yaw", 0.0),
                        s.getString("preset", config.getDefaultPreset()),
                        s.getString("target", "viewer")
                ));
            }
        }
        refreshDynamicTargets();
    }

    public StationDef createStation(String id, Location loc, String presetId, String targetSpec) throws IOException {
        String cleanId = PresetManager.sanitizeId(id);
        float stationYaw = Math3D.faceViewerYaw(loc.getYaw());
        StationDef def = new StationDef(
                cleanId,
                loc.getWorld().getName(),
                round2(loc.getX()),
                round2(loc.getY()),
                round2(loc.getZ()),
                round2f(stationYaw),
                presetId != null && !presetId.isBlank() ? presetId : config.getDefaultPreset(),
                targetSpec != null && !targetSpec.isBlank() ? targetSpec : "viewer"
        );
        stations.put(cleanId, def);
        saveToDisk();
        refreshDynamicTargets();
        return def;
    }

    public boolean removeStation(String id) throws IOException {
        String key = id.toLowerCase(Locale.ROOT);
        StationDef removed = stations.remove(key);
        if (removed == null) return false;
        despawnStation(key);
        saveToDisk();
        return true;
    }

    public void saveToDisk() throws IOException {
        YamlConfiguration cfg = storage.loadCommentPreserving(getFile());
        cfg.set("config-version", 1);
        cfg.set("stations", null);
        for (StationDef def : stations.values()) {
            String base = "stations/" + def.id();
            cfg.set(base + "/world", def.worldName());
            cfg.set(base + "/x", def.x());
            cfg.set(base + "/y", def.y());
            cfg.set(base + "/z", def.z());
            cfg.set(base + "/yaw", def.yaw());
            cfg.set(base + "/preset", def.presetId());
            cfg.set(base + "/target", def.targetSpec());
        }
        storage.saveWithBackup(getFile(), cfg);
    }

    public Collection<StationDef> all() {
        return Collections.unmodifiableCollection(stations.values());
    }

    public StationDef get(String id) {
        return id == null ? null : stations.get(id.toLowerCase(Locale.ROOT));
    }

    public void tick(int deltaTicks) {
        long now = System.currentTimeMillis();
        if ((now - lastTargetRefreshMs) >= config.getStationTargetRefreshSeconds() * 1000L) {
            lastTargetRefreshMs = now;
            refreshDynamicTargets();
        }

        double viewDistSq = config.getStationViewDistance() * config.getStationViewDistance();

        for (StationDef def : stations.values()) {
            World world = Bukkit.getWorld(def.worldName());
            if (world == null) continue;
            PresetModel.Preset preset = presetManager.get(def.presetId());
            if (preset == null) continue;

            Map<UUID, HologramSession> views = activeViews.computeIfAbsent(def.id().toLowerCase(Locale.ROOT), k -> new ConcurrentHashMap<>());

            for (Player player : world.getPlayers()) {
                Location pl = player.getLocation();
                double dx = pl.getX() - def.x();
                double dy = pl.getY() - def.y();
                double dz = pl.getZ() - def.z();
                boolean inRange = (dx * dx + dy * dy + dz * dz) <= viewDistSq;
                HologramSession existing = views.get(player.getUniqueId());

                if (inRange) {
                    if (existing == null || existing.isDestroyed()) {
                        OfflinePlayer target = resolveTarget(def, player);
                        Math3D.Frame frame = Math3D.Frame.of(new Vector3d(def.x(), def.y(), def.z()), def.yaw(), 0f, 1.0f);
                        HologramSession session = new HologramSession(
                                player, target, preset, world, frame,
                                config.isAnimateStations(), true,
                                config, display, text, skins, items, scheduler,
                                null,
                                () -> views.remove(player.getUniqueId())
                        );
                        views.put(player.getUniqueId(), session);
                        session.spawn();
                    } else {
                        existing.tick(deltaTicks);
                    }
                } else if (existing != null) {
                    views.remove(player.getUniqueId());
                    existing.destroy();
                }
            }

            views.entrySet().removeIf(e -> {
                if (!e.getValue().getViewer().isOnline() || !e.getValue().getViewer().getWorld().equals(world)) {
                    e.getValue().destroy();
                    return true;
                }
                return false;
            });
        }
    }

    private void refreshDynamicTargets() {
        for (StationDef def : stations.values()) {
            String spec = def.targetSpec();
            if (spec != null && spec.toLowerCase(Locale.ROOT).startsWith("placeholder:")) {
                String papi = spec.substring(12).trim();
                Player any = Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
                String name = text.resolvePlaceholders(papi, any);
                if (name != null && !name.isBlank() && !name.equals(papi)) {
                    String prev = resolvedDynamicNames.put(def.id().toLowerCase(Locale.ROOT), name.trim());
                    if (!name.trim().equals(prev)) {
                        OfflinePlayer resolvedTarget = Bukkit.getOfflinePlayer(name.trim());
                        Map<UUID, HologramSession> views = activeViews.get(def.id().toLowerCase(Locale.ROOT));
                        if (views != null) {
                            for (HologramSession s : views.values()) {
                                s.setTarget(resolvedTarget);
                            }
                        }
                    }
                }
            }
        }
    }

    private OfflinePlayer resolveTarget(StationDef def, Player viewer) {
        String spec = def.targetSpec();
        if (spec == null || spec.isBlank() || spec.equalsIgnoreCase("viewer")) {
            return viewer;
        }
        String lower = spec.toLowerCase(Locale.ROOT);
        if (lower.startsWith("player:")) {
            String name = spec.substring(7).trim();
            Player online = Bukkit.getPlayerExact(name);
            return online != null ? online : Bukkit.getOfflinePlayer(name);
        }
        if (lower.startsWith("placeholder:")) {
            String cached = resolvedDynamicNames.get(def.id().toLowerCase(Locale.ROOT));
            if (cached != null && !cached.isBlank()) {
                Player online = Bukkit.getPlayerExact(cached);
                return online != null ? online : Bukkit.getOfflinePlayer(cached);
            }
        }
        return viewer;
    }

    public boolean handleClick(Player viewer, PacketInputListener.ClickButton button) {
        for (Map<UUID, HologramSession> views : activeViews.values()) {
            HologramSession s = views.get(viewer.getUniqueId());
            if (s != null && s.handleClick(button)) {
                return true;
            }
        }
        return false;
    }

    public void onPlayerQuit(UUID uuid) {
        for (Map<UUID, HologramSession> views : activeViews.values()) {
            HologramSession s = views.remove(uuid);
            if (s != null) s.destroy();
        }
    }

    public void despawnStation(String id) {
        Map<UUID, HologramSession> views = activeViews.remove(id.toLowerCase(Locale.ROOT));
        if (views != null) {
            for (HologramSession s : views.values()) s.destroy();
        }
    }

    public void despawnAll() {
        for (Map<UUID, HologramSession> views : activeViews.values()) {
            for (HologramSession s : views.values()) s.destroy();
        }
        activeViews.clear();
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static float round2f(float v) { return Math.round(v * 100.0f) / 100.0f; }
}
