package dev.holostats.preset;
import dev.holostats.config.YamlStorage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
public final class PresetManager {
    private final Plugin plugin;
    private final YamlStorage storage;
    private final Map<String, PresetModel.Preset> presets = new LinkedHashMap<>();

    public PresetManager(Plugin plugin, YamlStorage storage) {
        this.plugin = plugin;
        this.storage = storage;
    }

    public void reload() {
        presets.clear();
        File dir = new File(plugin.getDataFolder(), "presets");
        if (!dir.exists()) {

            dir.mkdirs();
        }
        File[] files = dir.listFiles((d, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return;
        java.util.Arrays.sort(files, java.util.Comparator.comparing(File::getName));
        for (File f : files) {
            String base = f.getName().substring(0, f.getName().length() - 4);
            YamlConfiguration cfg = storage.loadCommentPreserving(f);
            PresetModel.Preset preset = PresetModel.fromYaml(base, cfg);
            presets.put(preset.id().toLowerCase(Locale.ROOT), preset);
        }
        plugin.getLogger().info("Loaded " + presets.size() + " preset(s): " + String.join(", ", presets.keySet()));
    }
    public PresetModel.Preset get(String id) {
        if (id == null) return null;
        return presets.get(id.toLowerCase(Locale.ROOT));
    }

    public PresetModel.Preset parseDraft(String id, YamlConfiguration draft) {
        return PresetModel.fromYaml(id, draft);
    }

    public Collection<PresetModel.Preset> all() {
        return Collections.unmodifiableCollection(presets.values());
    }

    public Set<String> ids() {
        return Collections.unmodifiableSet(presets.keySet());
    }

    public File getFile(String id) {
        return new File(new File(plugin.getDataFolder(), "presets"), id.toLowerCase(Locale.ROOT) + ".yml");
    }

    public String getRelativePath(String id) {
        return "presets/" + id.toLowerCase(Locale.ROOT) + ".yml";
    }

    public PresetModel.Preset createBlank(String rawId) throws IOException {
        String id = sanitizeId(rawId);
        File file = getFile(id);
        String starter = """
                config-version: 1
                id: "%s"
                display-name: "%s"
                allow-everyone: true
                theme-overrides: {}

                elements:
                  title:
                    type: text
                    wave: 1
                    offset: { x: 0.0, y: 2.5, z: 0.02 }
                    scale: 1.15
                    text: "<{accent}><bold>%s</bold></{accent}> <#666666>/</#666666> <white><bold>%%player_name%%</bold></white>"
                    enter: fade
                    exit: mirror
                    enter-delay: 0
                    enter-ticks: 8
                  statue:
                    type: statue
                    wave: 2
                    offset: { x: 0.0, y: 0.34, z: 0.0 }
                    look-at-viewer: true
                  close:
                    type: button
                    wave: 1
                    offset: { x: 1.8, y: 2.5, z: 0.03 }
                    width: 0.36
                    height: 0.36
                    label: "<#CCCCCC>×</#CCCCCC>"
                    hover-label: "<{accent}><bold>×</bold></{accent}>"
                    action: "[close]"
                """.formatted(id, id.toUpperCase(Locale.ROOT), id.toUpperCase(Locale.ROOT));
        storage.saveRawWithBackup(file, starter);
        reload();
        return get(id);
    }

    public PresetModel.Preset clonePreset(String sourceId, String newId) throws IOException {
        String id = sanitizeId(newId);
        File src = getFile(sourceId);
        if (!src.isFile()) {
            return createBlank(id);
        }
        YamlConfiguration cfg = storage.loadCommentPreserving(src);
        cfg.set("id", id);
        cfg.set("display-name", Character.toUpperCase(id.charAt(0)) + id.substring(1));
        storage.saveWithBackup(getFile(id), cfg);
        reload();
        return get(id);
    }

    public File deletePreset(String id) throws IOException {
        File file = getFile(id);
        File backup = null;
        if (file.isFile()) {
            backup = storage.createBackup(file);
            Files.deleteIfExists(file.toPath());
        }
        presets.remove(id.toLowerCase(Locale.ROOT));
        return backup;
    }

    public static String sanitizeId(String raw) {
        String clean = raw == null ? "custom" : raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        return clean.isEmpty() ? "custom" : clean;
    }
}
