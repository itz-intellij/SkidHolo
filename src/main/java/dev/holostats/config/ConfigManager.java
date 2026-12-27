package dev.holostats.config;

import dev.holostats.util.ColorUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
public final class ConfigManager {
    private final Plugin plugin;
    private final YamlStorage storage;
    private YamlConfiguration config;
    private YamlConfiguration messages;
    private String defaultPreset = "classic";
    private boolean demoMode = false;
    private int commandCooldownSeconds = 3;
    private int clickCooldownTicks = 6;
    private Set<String> disabledWorlds = Set.of();
    private double spawnDistance = 3.65;
    private double spawnHeightOffset = 0.05;
    private boolean lockPitch = true;
    private double autoCloseDistance = 11.5;
    private double stationViewDistance = 16.0;
    private int stationTargetRefreshSeconds = 30;
    private int tickInterval = 2;
    private int placeholderRefreshTicks = 60;
    private int interpolationTicks = 4;
    private double raycastMaxDistance = 8.5;
    private int brightnessBlock = 15;
    private int brightnessSky = 15;
    private boolean leftClickActivates = true;
    private boolean rightClickActivates = true;
    private double dismissGraceSeconds = 5.0;
    private String statsCommandName = "stats";
    private List<String> statsAliases = List.of("pstats", "playerstats");
    private String adminCommandName = "holostats";
    private List<String> adminAliases = List.of("hs", "holo");
    private String leaderboardCommandName = "leaderboards";
    private List<String> leaderboardAliases = List.of("leaderboard", "lb", "hololb", "leaderbords", "topboards");
    private Map<String, String> presetShortcuts = new LinkedHashMap<>();
    private Map<String, String> themeTokens = new LinkedHashMap<>();
    private boolean summonEnabled = true;
    private boolean animateStations = false;
    private int summonDurationTicks = 10;
    private int centerDelayTicks = 2;
    private int panelsDelayTicks = 4;
    private int carouselDelayTicks = 6;
    private boolean particlesEnabled = false;
    private String primaryParticle = "END_ROD";
    private String dustColor = "{accent}";
    private float dustSize = 1.15f;
    private int ringPoints = 24;
    private final Map<String, SoundEffect> sounds = new HashMap<>();
    private final Map<String, String> placeholderDefaults = new LinkedHashMap<>();
    private final Map<String, String> demoValues = new LinkedHashMap<>();
    public ConfigManager(Plugin plugin, YamlStorage storage) {
        this.plugin = plugin;
        this.storage = storage;
    }
    public void saveDefaultsIfMissing() {
        ensureResource("config.yml");
        ensureResource("messages.yml");
        ensureResource("leaderboards.yml");
        ensureResource("leaderboards/themes.yml");
        ensureResource("stations.yml");
        ensureResource("presets/classic.yml");
        ensureResource("presets/cards.yml");
        ensureResource("presets/profile.yml");
        ensureResource("scenes/lobby_scene.yml");
        File lbDir = new File(plugin.getDataFolder(), "leaderboards");
        File[] existingBoards = lbDir.listFiles((d, n) -> n.endsWith(".yml") && !n.equalsIgnoreCase("themes.yml"));
        if (existingBoards == null || existingBoards.length == 0) {
            ensureResource("leaderboards/top_kills.yml");
            ensureResource("leaderboards/top_deaths.yml");
            ensureResource("leaderboards/top_playtime.yml");
            ensureResource("leaderboards/top_balance.yml");
            ensureResource("leaderboards/top_mobkills.yml");
        }
    }
    private void ensureResource(String relativePath) {
        File out = new File(plugin.getDataFolder(), relativePath);
        if (!out.exists()) {
            File parent = out.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            if (plugin.getResource(relativePath) != null) {
                plugin.saveResource(relativePath, false);
            }
        }
    }
    public void reload() {
        saveDefaultsIfMissing();
        this.config = storage.loadCommentPreserving(new File(plugin.getDataFolder(), "config.yml"));
        this.messages = storage.loadCommentPreserving(new File(plugin.getDataFolder(), "messages.yml"));
        defaultPreset = config.getString("general/default-preset", "classic");
        demoMode = config.getBoolean("general/demo-mode", false);
        commandCooldownSeconds = Math.max(0, config.getInt("general/command-cooldown-seconds", 3));
        clickCooldownTicks = Math.max(1, config.getInt("general/click-cooldown-ticks", 6));
        disabledWorlds = new HashSet<>(config.getStringList("general/disabled-worlds"));
        spawnDistance = config.getDouble("general/spawn-distance", 3.65);
        spawnHeightOffset = config.getDouble("general/spawn-height-offset", 0.05);
        lockPitch = config.getBoolean("general/lock-pitch", true);
        autoCloseDistance = config.getDouble("general/auto-close-distance", 11.5);
        stationViewDistance = config.getDouble("general/station-view-distance", 16.0);
        stationTargetRefreshSeconds = Math.max(1, config.getInt("general/station-target-refresh-seconds", 30));
        tickInterval = Math.max(1, config.getInt("general/tick-interval", 2));
        placeholderRefreshTicks = Math.max(0, config.getInt("general/placeholder-refresh-ticks", 60));
        interpolationTicks = Math.max(0, config.getInt("general/interpolation-ticks", 4));
        raycastMaxDistance = Math.max(1.0, config.getDouble("general/raycast-max-distance", 8.5));
        brightnessBlock = clamp(config.getInt("general/brightness-block", 15), 0, 15);
        brightnessSky = clamp(config.getInt("general/brightness-sky", 15), 0, 15);
        leftClickActivates = config.getBoolean("general/left-click-activates", true);
        rightClickActivates = config.getBoolean("general/right-click-activates", true);
        dismissGraceSeconds = Math.max(0.0, Math.min(300.0, config.getDouble("general/dismiss-grace-seconds", 5.0)));

        statsCommandName = config.getString("commands/stats/name", "stats");
        statsAliases = config.getStringList("commands/stats/aliases");
        if (statsAliases.isEmpty()) statsAliases = List.of("pstats", "playerstats");
        adminCommandName = config.getString("commands/admin/name", "holostats");
        adminAliases = config.getStringList("commands/admin/aliases");
        if (adminAliases.isEmpty()) adminAliases = List.of("hs", "holo");
        leaderboardCommandName = config.getString("commands/leaderboards/name", "leaderboards");
        leaderboardAliases = config.getStringList("commands/leaderboards/aliases");
        if (leaderboardAliases.isEmpty()) leaderboardAliases = List.of("leaderboard", "lb", "hololb", "topboards");

        presetShortcuts = new LinkedHashMap<>();
        ConfigurationSection shortcutSec = config.getConfigurationSection("commands/preset-shortcuts");
        if (shortcutSec != null) {
            for (String key : shortcutSec.getKeys(false)) {
                String presetId = shortcutSec.getString(key, "");
                if (!presetId.isBlank()) {
                    presetShortcuts.put(key.toLowerCase(), presetId);
                }
            }
        }
        if (presetShortcuts.isEmpty()) {
            presetShortcuts.put("stats2", "cards");
            presetShortcuts.put("cardstats", "cards");
        }

        themeTokens = new LinkedHashMap<>();
        themeTokens.put("accent", config.getString("theme/accent", "#E62228"));
        themeTokens.put("track", config.getString("theme/track", "#34323E"));
        themeTokens.put("panel-outer", config.getString("theme/panel-outer", "#FF08080C"));
        themeTokens.put("panel-inner", config.getString("theme/panel-inner", "#FF14121C"));
        themeTokens.put("checker-a", config.getString("theme/checker-a", "#FF1B1826"));
        themeTokens.put("checker-b", config.getString("theme/checker-b", "#FF131019"));
        themeTokens.put("label", config.getString("theme/label", "#55FFFF"));
        themeTokens.put("value", config.getString("theme/value", "#FFFFFF"));
        themeTokens.put("muted", config.getString("theme/muted", "#AAAAAA"));
        ConfigurationSection themeSec = config.getConfigurationSection("theme");
        if (themeSec != null) {
            for (String k : themeSec.getKeys(false)) {
                themeTokens.put(k, themeSec.getString(k, ""));
            }
        }

        summonEnabled = config.getBoolean("summon-animation/enabled", true);
        animateStations = config.getBoolean("summon-animation/animate-stations", false);
        summonDurationTicks = Math.max(1, config.getInt("summon-animation/duration-ticks", 10));
        centerDelayTicks = Math.max(0, config.getInt("summon-animation/center-delay-ticks", 2));
        panelsDelayTicks = Math.max(0, config.getInt("summon-animation/panels-delay-ticks", 4));
        carouselDelayTicks = Math.max(0, config.getInt("summon-animation/carousel-delay-ticks", 6));
        particlesEnabled = config.getBoolean("summon-animation/particles-enabled", false);
        primaryParticle = config.getString("summon-animation/primary-particle", "END_ROD");
        dustColor = config.getString("summon-animation/dust-color", "{accent}");
        dustSize = (float) config.getDouble("summon-animation/dust-size", 1.15);
        ringPoints = Math.max(4, config.getInt("summon-animation/ring-points", 24));

        sounds.clear();
        ConfigurationSection soundSec = config.getConfigurationSection("sounds");
        if (soundSec != null) {
            for (String key : soundSec.getKeys(false)) {
                ConfigurationSection s = soundSec.getConfigurationSection(key);
                if (s != null) {
                    sounds.put(key, new SoundEffect(
                            s.getBoolean("enabled", true),
                            s.getString("sound", "UI_BUTTON_CLICK"),
                            (float) s.getDouble("volume", 0.5),
                            (float) s.getDouble("pitch", 1.0)
                    ));
                }
            }
        }

        placeholderDefaults.clear();
        ConfigurationSection defSec = config.getConfigurationSection("placeholder-defaults");
        if (defSec != null) {
            for (String key : defSec.getKeys(false)) {
                placeholderDefaults.put(key, defSec.getString(key, "0"));
            }
        }

        demoValues.clear();
        ConfigurationSection demoSec = config.getConfigurationSection("demo-values");
        if (demoSec != null) {
            for (String key : demoSec.getKeys(false)) {
                demoValues.put(key, demoSec.getString(key, "0"));
            }
        }
    }

    public void playSound(Player player, String key) {
        SoundEffect fx = sounds.get(key);
        if (fx != null) {
            fx.play(player);
        }
    }

    public SoundEffect getSound(String key) {
        return sounds.get(key);
    }

    public Map<String, SoundEffect> getSounds() {
        return Collections.unmodifiableMap(sounds);
    }

    public String getRawMessage(String key) {
        return messages != null ? messages.getString(key, "") : "";
    }

    public void sendMessage(CommandSender sender, String key, String... replacements) {
        String raw = getRawMessage(key);
        if (raw == null || raw.isEmpty()) return;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            raw = raw.replace(replacements[i], replacements[i + 1]);
        }
        Component comp = ColorUtil.parseMiniAndLegacy(raw);
        sender.sendMessage(comp);
    }

    public String resolveThemeTokens(String input, Map<String, String> overrides) {
        if (input == null || !input.contains("{")) return input;
        String out = input;
        if (overrides != null) {
            for (var e : overrides.entrySet()) {
                out = out.replace("{" + e.getKey() + "}", e.getValue());
            }
        }
        for (var e : themeTokens.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue());
        }
        return out;
    }

    public int getPackedBrightness() {
        return (brightnessBlock << 4) | (brightnessSky << 20);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public YamlConfiguration getRawConfig() { return config; }
    public YamlConfiguration getRawMessages() { return messages; }
    public String getDefaultPreset() { return defaultPreset; }
    public boolean isDemoMode() { return demoMode; }
    public int getCommandCooldownSeconds() { return commandCooldownSeconds; }
    public int getClickCooldownTicks() { return clickCooldownTicks; }
    public Set<String> getDisabledWorlds() { return disabledWorlds; }
    public double getSpawnDistance() { return spawnDistance; }
    public double getSpawnHeightOffset() { return spawnHeightOffset; }
    public boolean isLockPitch() { return lockPitch; }
    public double getAutoCloseDistance() { return autoCloseDistance; }
    public double getStationViewDistance() { return stationViewDistance; }
    public int getStationTargetRefreshSeconds() { return stationTargetRefreshSeconds; }
    public int getTickInterval() { return tickInterval; }
    public int getPlaceholderRefreshTicks() { return placeholderRefreshTicks; }
    public int getInterpolationTicks() { return interpolationTicks; }
    public double getRaycastMaxDistance() { return raycastMaxDistance; }
    public int getBrightnessBlock() { return brightnessBlock; }
    public int getBrightnessSky() { return brightnessSky; }
    public boolean isLeftClickActivates() { return leftClickActivates; }
    public boolean isRightClickActivates() { return rightClickActivates; }
    public double getDismissGraceSeconds() { return dismissGraceSeconds; }
    public String getStatsCommandName() { return statsCommandName; }
    public List<String> getStatsAliases() { return statsAliases; }
    public String getAdminCommandName() { return adminCommandName; }
    public List<String> getAdminAliases() { return adminAliases; }
    public String getLeaderboardCommandName() { return leaderboardCommandName; }
    public List<String> getLeaderboardAliases() { return leaderboardAliases; }
    public Map<String, String> getPresetShortcuts() { return Collections.unmodifiableMap(presetShortcuts); }
    public Map<String, String> getThemeTokens() { return Collections.unmodifiableMap(themeTokens); }
    public boolean isSummonEnabled() { return summonEnabled; }
    public boolean isAnimateStations() { return animateStations; }
    public int getSummonDurationTicks() { return summonDurationTicks; }
    public int getCenterDelayTicks() { return centerDelayTicks; }
    public int getPanelsDelayTicks() { return panelsDelayTicks; }
    public int getCarouselDelayTicks() { return carouselDelayTicks; }
    public boolean isParticlesEnabled() { return particlesEnabled; }
    public String getPrimaryParticle() { return primaryParticle; }
    public String getDustColor() { return dustColor; }
    public float getDustSize() { return dustSize; }
    public int getRingPoints() { return ringPoints; }
    public Map<String, String> getPlaceholderDefaults() { return Collections.unmodifiableMap(placeholderDefaults); }
    public Map<String, String> getDemoValues() { return Collections.unmodifiableMap(demoValues); }
}
