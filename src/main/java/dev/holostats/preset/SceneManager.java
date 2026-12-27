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
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
public final class SceneManager {
    public record SlideDef(String presetId, int durationSeconds, int fadeTicks) {}
    public record SceneDef(
            String id,
            boolean enabled,
            String worldName,
            double x,
            double y,
            double z,
            float yaw,
            double viewDistance,
            String targetSpec,
            List<SlideDef> slides
    ) {}

    private static final class SceneViewerState {
        HologramSession session;
        int slideIndex = 0;
        long nextSlideAtMs = 0L;
        long dismissedUntilMs = 0L;
    }

    private final Plugin plugin;
    private final YamlStorage storage;
    private final ConfigManager config;
    private final PresetManager presetManager;
    private final PacketDisplayEngine display;
    private final TextProcessor text;
    private final SkinService skins;
    private final CustomItemResolver items;
    private final TaskScheduler scheduler;

    private final Map<String, SceneDef> scenes = new LinkedHashMap<>();
    private final Map<String, Map<UUID, SceneViewerState>> activeViews = new ConcurrentHashMap<>();

    public SceneManager(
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

    public File getScenesDir() {
        return new File(plugin.getDataFolder(), "scenes");
    }

    public File getSceneFile(String id) {
        return new File(getScenesDir(), id.toLowerCase(Locale.ROOT) + ".yml");
    }

    public void reload() {
        despawnAll();
        scenes.clear();
        File dir = getScenesDir();
        if (!dir.exists()) {

            dir.mkdirs();
        }
        File[] files = dir.listFiles((d, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return;
        for (File f : files) {
            String base = f.getName().substring(0, f.getName().length() - 4);
            YamlConfiguration cfg = storage.loadCommentPreserving(f);
            String id = cfg.getString("id", base);
            List<SlideDef> slides = new ArrayList<>();
            for (Map<?, ?> m : cfg.getMapList("slides")) {
                String p = m.get("preset") != null ? m.get("preset").toString() : config.getDefaultPreset();
                int dur = m.get("duration-seconds") instanceof Number n ? n.intValue() : 20;
                int fade = m.get("fade-ticks") instanceof Number n ? n.intValue() : 8;
                slides.add(new SlideDef(p, Math.max(3, dur), Math.max(0, fade)));
            }
            if (slides.isEmpty()) {
                slides.add(new SlideDef(config.getDefaultPreset(), 20, 8));
            }
            SceneDef def = new SceneDef(
                    id,
                    cfg.getBoolean("enabled", true),
                    cfg.getString("world", "world"),
                    cfg.getDouble("x", 0.5),
                    cfg.getDouble("y", 65.0),
                    cfg.getDouble("z", 0.5),
                    (float) cfg.getDouble("yaw", 0.0),
                    cfg.getDouble("view-distance", config.getStationViewDistance()),
                    cfg.getString("target", "viewer"),
                    slides
            );
            scenes.put(id.toLowerCase(Locale.ROOT), def);
        }
    }

    public SceneDef createScene(String rawId, Location loc, String presetId) throws IOException {
        String id = PresetManager.sanitizeId(rawId);
        String p = (presetId == null || presetId.isBlank()) ? config.getDefaultPreset() : presetId;
        float yaw = Math3D.faceViewerYaw(loc.getYaw());
        String content = """
                config-version: 1
                id: "%s"
                enabled: true
                world: "%s"
                x: %.2f
                y: %.2f
                z: %.2f
                yaw: %.2f
                view-distance: %.1f
                target: "viewer"
                slides:
                  - preset: "%s"
                    duration-seconds: 20
                    fade-ticks: 8
                """.formatted(id, loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), yaw,
                config.getStationViewDistance(), p);
        storage.saveRawWithBackup(getSceneFile(id), content);
        reload();
        return get(id);
    }

    public boolean removeScene(String id) throws IOException {
        String key = id.toLowerCase(Locale.ROOT);
        SceneDef removed = scenes.remove(key);
        if (removed == null) return false;
        despawnScene(key);
        File f = getSceneFile(key);
        if (f.isFile()) {
            storage.createBackup(f);
            Files.deleteIfExists(f.toPath());
        }
        return true;
    }

    public Collection<SceneDef> all() {
        return Collections.unmodifiableCollection(scenes.values());
    }

    public SceneDef get(String id) {
        return id == null ? null : scenes.get(id.toLowerCase(Locale.ROOT));
    }

    public Location getAnchorLocation(SceneDef def) {
        if (def == null) return null;
        World w = Bukkit.getWorld(def.worldName());
        if (w == null) return null;
        return new Location(w, def.x(), def.y(), def.z(), def.yaw(), 0f);
    }

    public void tick(int deltaTicks) {
        long now = System.currentTimeMillis();
        for (SceneDef def : scenes.values()) {
            if (!def.enabled() || def.slides().isEmpty()) continue;
            World world = Bukkit.getWorld(def.worldName());
            if (world == null) continue;
            double distSq = def.viewDistance() * def.viewDistance();
            Map<UUID, SceneViewerState> states = activeViews.computeIfAbsent(def.id().toLowerCase(Locale.ROOT), k -> new ConcurrentHashMap<>());

            for (Player player : world.getPlayers()) {
                Location pl = player.getLocation();
                double dx = pl.getX() - def.x();
                double dy = pl.getY() - def.y();
                double dz = pl.getZ() - def.z();
                boolean inRange = (dx * dx + dy * dy + dz * dz) <= distSq;

                SceneViewerState state = states.get(player.getUniqueId());
                if (!inRange) {
                    if (state != null) {
                        if (state.session != null) state.session.destroy();
                        states.remove(player.getUniqueId());
                    }
                    continue;
                }

                if (state == null) {
                    state = new SceneViewerState();
                    states.put(player.getUniqueId(), state);
                }

                if (now < state.dismissedUntilMs) {
                    continue;
                }

                if (state.session == null || state.session.isDestroyed()) {
                    spawnSlide(def, player, state, now);
                } else {
                    if (def.slides().size() > 1 && now >= state.nextSlideAtMs) {
                        state.session.destroy();
                        state.slideIndex = (state.slideIndex + 1) % def.slides().size();
                        spawnSlide(def, player, state, now);
                    } else {
                        state.session.tick(deltaTicks);
                    }
                }
            }

            states.entrySet().removeIf(e -> {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p == null || !p.isOnline() || !p.getWorld().equals(world)) {
                    if (e.getValue().session != null) e.getValue().session.destroy();
                    return true;
                }
                return false;
            });
        }
    }

    private void spawnSlide(SceneDef def, Player viewer, SceneViewerState state, long now) {
        SlideDef slide = def.slides().get(state.slideIndex % def.slides().size());
        PresetModel.Preset preset = presetManager.get(slide.presetId());
        if (preset == null) return;
        OfflinePlayer target = resolveTarget(def, viewer);
        Math3D.Frame frame = Math3D.Frame.of(new Vector3d(def.x(), def.y(), def.z()), def.yaw(), 0f, 1.0f);
        HologramSession session = new HologramSession(
                viewer, target, preset, viewer.getWorld(), frame,
                true, true,
                config, display, text, skins, items, scheduler,
                null,
                () -> {
                    state.session = null;
                    long graceMs = Math.round(config.getDismissGraceSeconds() * 1000.0);
                    state.dismissedUntilMs = System.currentTimeMillis() + graceMs;
                }
        );
        state.session = session;
        state.nextSlideAtMs = now + slide.durationSeconds() * 1000L;
        session.spawn();
    }

    private OfflinePlayer resolveTarget(SceneDef def, Player viewer) {
        String spec = def.targetSpec();
        if (spec == null || spec.isBlank() || spec.equalsIgnoreCase("viewer")) return viewer;
        if (spec.toLowerCase(Locale.ROOT).startsWith("player:")) {
            String name = spec.substring(7).trim();
            Player online = Bukkit.getPlayerExact(name);
            return online != null ? online : Bukkit.getOfflinePlayer(name);
        }
        return viewer;
    }

    public boolean handleClick(Player viewer, PacketInputListener.ClickButton button) {
        for (Map<UUID, SceneViewerState> map : activeViews.values()) {
            SceneViewerState st = map.get(viewer.getUniqueId());
            if (st != null && st.session != null && st.session.handleClick(button)) {
                return true;
            }
        }
        return false;
    }

    public void onPlayerQuit(UUID uuid) {
        for (Map<UUID, SceneViewerState> map : activeViews.values()) {
            SceneViewerState st = map.remove(uuid);
            if (st != null && st.session != null) st.session.destroy();
        }
    }

    public void despawnScene(String id) {
        Map<UUID, SceneViewerState> map = activeViews.remove(id.toLowerCase(Locale.ROOT));
        if (map != null) {
            for (SceneViewerState st : map.values()) {
                if (st.session != null) st.session.destroy();
            }
        }
    }

    public void despawnAll() {
        for (Map<UUID, SceneViewerState> map : activeViews.values()) {
            for (SceneViewerState st : map.values()) {
                if (st.session != null) st.session.destroy();
            }
        }
        activeViews.clear();
    }
}
