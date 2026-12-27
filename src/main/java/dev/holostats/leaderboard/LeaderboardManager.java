package dev.holostats.leaderboard;

import dev.holostats.config.YamlStorage;
import dev.holostats.preset.PresetManager;
import dev.holostats.scheduler.TaskScheduler;
import dev.holostats.util.Math3D;
import dev.holostats.util.TextProcessor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LeaderboardManager {

    private final Plugin plugin;
    private final YamlStorage storage;
    private final TextProcessor text;
    private final TaskScheduler scheduler;

    private int cacheSeconds = 30;
    private List<String> excludedNamePrefixes = List.of(".");
    private int placeholderPlayersPerTick = 200;
    private boolean showEmptyFillerRows = true;

    private final Map<String, LeaderboardModel.ThemePalette> themes = new LinkedHashMap<>();
    private final Map<String, LeaderboardModel.BoardDefinition> boards = new LinkedHashMap<>();
    private final Map<String, LeaderboardModel.DisplayDefinition> displays = new LinkedHashMap<>();

    private final Map<String, Map<String, Double>> customScores = new ConcurrentHashMap<>();

    private final Map<String, Map<String, StoredScore>> rememberedScores = new ConcurrentHashMap<>();

    private final Map<String, List<LeaderboardModel.RankedEntry>> rankedCache = new ConcurrentHashMap<>();
    private final Map<String, Long> lastScanMs = new ConcurrentHashMap<>();
    private final Map<String, Integer> offlineScanCursor = new ConcurrentHashMap<>();
    private boolean boardValuesDirty = false;

    public record StoredScore(UUID uuid, String name, double value) {}

    public LeaderboardManager(Plugin plugin, YamlStorage storage, TextProcessor text, TaskScheduler scheduler) {
        this.plugin = plugin;
        this.storage = storage;
        this.text = text;
        this.scheduler = scheduler;
    }

    public File getMainFile() { return new File(plugin.getDataFolder(), "leaderboards.yml"); }
    public File getBoardsDir() { return new File(plugin.getDataFolder(), "leaderboards"); }
    public File getThemesFile() { return new File(getBoardsDir(), "themes.yml"); }
    public File getBoardFile(String id) { return new File(getBoardsDir(), id.toLowerCase(Locale.ROOT) + ".yml"); }
    public File getBoardValuesFile() { return new File(plugin.getDataFolder(), "board-values.yml"); }

    public void reload() {
        themes.clear();
        boards.clear();
        displays.clear();
        customScores.clear();

        if (!getBoardsDir().exists()) {

            getBoardsDir().mkdirs();
        }

        YamlConfiguration mainCfg = storage.loadCommentPreserving(getMainFile());
        migrateLegacyBoardsIfNeeded(mainCfg);

        cacheSeconds = Math.max(5, mainCfg.getInt("leaderboard-settings/cache-seconds", 30));
        excludedNamePrefixes = mainCfg.getStringList("leaderboard-settings/excluded-name-prefixes");
        if (excludedNamePrefixes.isEmpty()) excludedNamePrefixes = List.of(".");
        placeholderPlayersPerTick = Math.max(10, mainCfg.getInt("leaderboard-settings/placeholder-players-per-tick", 200));
        showEmptyFillerRows = mainCfg.getBoolean("leaderboard-settings/show-empty-filler-rows", true);

        loadThemes();

        File[] boardFiles = getBoardsDir().listFiles((d, n) ->
                n.toLowerCase(Locale.ROOT).endsWith(".yml") && !n.equalsIgnoreCase("themes.yml"));
        if (boardFiles != null) {
            java.util.Arrays.sort(boardFiles, Comparator.comparing(File::getName));
            for (File f : boardFiles) {
                String id = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
                YamlConfiguration bcfg = storage.loadCommentPreserving(f);
                boards.put(id, LeaderboardModel.parseBoard(id, bcfg));
            }
        }

        ConfigurationSection dispSec = mainCfg.getConfigurationSection("displays");
        if (dispSec != null) {
            for (String id : dispSec.getKeys(false)) {
                ConfigurationSection ds = dispSec.getConfigurationSection(id);
                if (ds == null) continue;
                displays.put(id.toLowerCase(Locale.ROOT), new LeaderboardModel.DisplayDefinition(
                        id,
                        ds.getBoolean("auto-start", false),
                        ds.getString("world", "world"),
                        ds.getDouble("x", 0.5),
                        ds.getDouble("y", 70.0),
                        ds.getDouble("z", 0.5),
                        (float) ds.getDouble("yaw", 0.0),
                        (float) ds.getDouble("pitch", 0.0),
                        (float) ds.getDouble("scale", 1.0),
                        ds.getDouble("view-distance", 32.0),
                        ds.getStringList("rotation"),
                        LeaderboardModel.LayoutConfig.fromSection(ds.getConfigurationSection("layout")),
                        LeaderboardModel.InspectConfig.fromSection(ds.getConfigurationSection("inspect"))
                ));
            }
        }

        ConfigurationSection csSec = mainCfg.getConfigurationSection("custom-scores");
        if (csSec != null) {
            for (String boardId : csSec.getKeys(false)) {
                ConfigurationSection bSec = csSec.getConfigurationSection(boardId);
                if (bSec == null) continue;
                Map<String, Double> map = new ConcurrentHashMap<>();
                for (String playerName : bSec.getKeys(false)) {
                    map.put(playerName, bSec.getDouble(playerName, 0.0));
                }
                customScores.put(boardId.toLowerCase(Locale.ROOT), map);
            }
        }

        loadRememberedScores();
        refreshAllBoards(true);
    }

    private void migrateLegacyBoardsIfNeeded(YamlConfiguration mainCfg) {
        ConfigurationSection legacy = mainCfg.getConfigurationSection("leaderboards");
        if (legacy == null || legacy.getKeys(false).isEmpty()) return;
        int migrated = 0;
        for (String id : legacy.getKeys(false)) {
            ConfigurationSection s = legacy.getConfigurationSection(id);
            if (s == null) continue;
            File out = getBoardFile(id);
            if (!out.exists()) {
                YamlConfiguration single = new YamlConfiguration();
                single.options().pathSeparator(YamlStorage.PATH_SEPARATOR);
                single.set("config-version", 1);
                for (String key : s.getKeys(true)) {
                    if (!s.isConfigurationSection(key)) {
                        single.set(key, s.get(key));
                    }
                }
                try {
                    storage.saveWithBackup(out, single);
                    migrated++;
                } catch (IOException e) {
                    plugin.getLogger().warning("Failed migrating legacy board " + id + ": " + e.getMessage());
                }
            }
        }
        mainCfg.set("leaderboards", null);
        mainCfg.set("config-version", 2);
        try {
            storage.saveWithBackup(getMainFile(), mainCfg);
            if (migrated > 0) {
                plugin.getLogger().info("Migrated " + migrated + " legacy board(s) from leaderboards.yml to leaderboards/<id>.yml.");
            }
        } catch (IOException ignored) {
        }
    }

    private void loadThemes() {
        YamlConfiguration cfg = storage.loadCommentPreserving(getThemesFile());
        ConfigurationSection sec = cfg.getConfigurationSection("themes");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(id);
                if (s == null) continue;
                themes.put(id.toLowerCase(Locale.ROOT),
                        LeaderboardModel.ThemePalette.fromSection(id, s, LeaderboardModel.ThemePalette.DEFAULT_CRIMSON));
            }
        }
        themes.putIfAbsent("crimson", LeaderboardModel.ThemePalette.DEFAULT_CRIMSON);
    }

    public LeaderboardModel.ThemePalette resolveTheme(LeaderboardModel.BoardDefinition board) {
        LeaderboardModel.ThemePalette base = LeaderboardModel.ThemePalette.DEFAULT_CRIMSON;
        if (board != null && board.themePreset() != null && !board.themePreset().isBlank()) {
            LeaderboardModel.ThemePalette named = themes.get(board.themePreset().toLowerCase(Locale.ROOT));
            if (named != null) {
                base = named;
            } else {
                plugin.getLogger().warning("Unknown leaderboard theme preset '" + board.themePreset()
                        + "' in board '" + board.id() + "', falling back to inline/default theme.");
            }
        }
        if (board != null) {
            base = base.withInlineOverrides(board.themeOverrides());
        }
        return base;
    }

    private void loadRememberedScores() {
        rememberedScores.clear();
        File f = getBoardValuesFile();
        if (!f.isFile()) return;
        YamlConfiguration cfg = storage.loadCommentPreserving(f);
        ConfigurationSection root = cfg.getConfigurationSection("boards");
        if (root == null) return;
        for (String boardId : root.getKeys(false)) {
            ConfigurationSection bSec = root.getConfigurationSection(boardId);
            if (bSec == null) continue;
            Map<String, StoredScore> map = new ConcurrentHashMap<>();
            for (String uuidStr : bSec.getKeys(false)) {
                ConfigurationSection pSec = bSec.getConfigurationSection(uuidStr);
                if (pSec == null) continue;
                try {
                    UUID uuid = UUID.fromString(uuidStr);
                    String name = pSec.getString("name", "Unknown");
                    double val = pSec.getDouble("value", 0.0);
                    map.put(uuidStr, new StoredScore(uuid, name, val));
                } catch (IllegalArgumentException ignored) {
                }
            }
            rememberedScores.put(boardId.toLowerCase(Locale.ROOT), map);
        }
    }

    public void saveRememberedScoresIfDirty() {
        if (!boardValuesDirty) return;
        boardValuesDirty = false;
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.options().pathSeparator(YamlStorage.PATH_SEPARATOR);
        for (var entry : rememberedScores.entrySet()) {
            String boardId = entry.getKey();
            for (var pEntry : entry.getValue().entrySet()) {
                StoredScore sc = pEntry.getValue();
                String path = "boards/" + boardId + "/" + pEntry.getKey();
                cfg.set(path + "/name", sc.name());
                cfg.set(path + "/value", sc.value());
            }
        }
        try {
            storage.saveRawWithBackup(getBoardValuesFile(), cfg.saveToString());
        } catch (IOException ignored) {
        }
    }

    public void refreshAllBoards(boolean force) {
        long now = System.currentTimeMillis();
        for (LeaderboardModel.BoardDefinition board : boards.values()) {
            if (!board.enabled()) continue;
            long last = lastScanMs.getOrDefault(board.id(), 0L);
            if (!force && (now - last) < cacheSeconds * 1000L) continue;
            lastScanMs.put(board.id(), now);
            scanBoard(board);
        }
    }

    public void scanBoard(LeaderboardModel.BoardDefinition board) {
        if (board == null) return;
        String id = board.id().toLowerCase(Locale.ROOT);
        switch (board.source()) {
            case CUSTOM -> {
                Map<String, Double> map = customScores.getOrDefault(id, Map.of());
                List<StoredScore> list = new ArrayList<>();
                for (var e : map.entrySet()) {
                    if (isExcluded(e.getKey())) continue;
                    if (e.getValue() < board.minimumValue()) continue;
                    OfflinePlayer op = Bukkit.getOfflinePlayer(e.getKey());
                    list.add(new StoredScore(op.getUniqueId(), e.getKey(), e.getValue()));
                }
                rankedCache.put(id, sortAndFormatTop10(board, list));
            }
            case STATISTIC -> {
                Statistic stat = resolveStatistic(board.statistic());
                if (stat == null) {
                    rankedCache.put(id, List.of());
                    return;
                }
                boolean isPlayTime = stat == Statistic.PLAY_ONE_MINUTE;
                scheduler.runAsync(() -> {
                    OfflinePlayer[] all = Bukkit.getOfflinePlayers();
                    List<StoredScore> list = new ArrayList<>();
                    for (OfflinePlayer op : all) {
                        String name = op.getName();
                        if (name == null || name.isBlank() || isExcluded(name)) continue;
                        double val;
                        try {
                            val = op.getStatistic(stat);
                            if (isPlayTime) val = val / 20.0;
                        } catch (Throwable ignored) {
                            continue;
                        }
                        if (val >= board.minimumValue()) {
                            list.add(new StoredScore(op.getUniqueId(), name, val));
                        }
                    }
                    rankedCache.put(id, sortAndFormatTop10(board, list));
                });
            }
            case PLACEHOLDER -> {

                Map<String, StoredScore> mem = rememberedScores.computeIfAbsent(id, k -> new ConcurrentHashMap<>());
                Collection<? extends Player> online = Bukkit.getOnlinePlayers();
                int scanned = 0;
                for (Player p : online) {
                    if (scanned >= placeholderPlayersPerTick) break;
                    if (isExcluded(p.getName())) continue;
                    double val = text.evaluateNumericPlaceholder(board.placeholder(), p);
                    if (val >= board.minimumValue() || mem.containsKey(p.getUniqueId().toString())) {
                        mem.put(p.getUniqueId().toString(), new StoredScore(p.getUniqueId(), p.getName(), val));
                        boardValuesDirty = true;
                    }
                    scanned++;
                }

                if (text.isPapiPresent()) {
                    OfflinePlayer[] offline = Bukkit.getOfflinePlayers();
                    if (offline.length > 0) {
                        int start = offlineScanCursor.getOrDefault(id, 0) % offline.length;
                        int budget = Math.min(offline.length, Math.max(10, placeholderPlayersPerTick - scanned));
                        for (int i = 0; i < budget; i++) {
                            OfflinePlayer op = offline[(start + i) % offline.length];
                            if (op.isOnline() || op.getName() == null || isExcluded(op.getName())) continue;
                            double val = text.evaluateNumericPlaceholder(board.placeholder(), op);
                            if (val > board.minimumValue() || mem.containsKey(op.getUniqueId().toString())) {
                                mem.put(op.getUniqueId().toString(), new StoredScore(op.getUniqueId(), op.getName(), val));
                                boardValuesDirty = true;
                            }
                        }
                        offlineScanCursor.put(id, (start + budget) % offline.length);
                    }
                }

                List<StoredScore> qualifying = new ArrayList<>();
                for (StoredScore sc : mem.values()) {
                    if (!isExcluded(sc.name()) && sc.value() >= board.minimumValue()) {
                        qualifying.add(sc);
                    }
                }
                rankedCache.put(id, sortAndFormatTop10(board, qualifying));
            }
        }
    }

    private List<LeaderboardModel.RankedEntry> sortAndFormatTop10(LeaderboardModel.BoardDefinition board, List<StoredScore> raw) {
        Comparator<StoredScore> cmp = Comparator.comparingDouble(StoredScore::value);
        if (!board.isAscending()) {
            cmp = cmp.reversed();
        }
        raw.sort(cmp.thenComparing(StoredScore::name, String.CASE_INSENSITIVE_ORDER));
        List<LeaderboardModel.RankedEntry> top = new ArrayList<>(10);
        int limit = Math.min(10, raw.size());
        for (int i = 0; i < limit; i++) {
            StoredScore sc = raw.get(i);
            top.add(new LeaderboardModel.RankedEntry(i + 1, sc.uuid(), sc.name(), sc.value(), board.formatScore(sc.value())));
        }
        return top;
    }

    private boolean isExcluded(String playerName) {
        if (playerName == null || playerName.isBlank()) return true;
        for (String pref : excludedNamePrefixes) {
            if (!pref.isEmpty() && playerName.startsWith(pref)) return true;
        }
        return false;
    }

    private static Statistic resolveStatistic(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim().toUpperCase(Locale.ROOT);
        if (clean.equals("PLAY_TIME") || clean.equals("PLAYTIME") || clean.equals("TIME_PLAYED")) {
            return Statistic.PLAY_ONE_MINUTE;
        }
        try {
            return Statistic.valueOf(clean);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public LeaderboardModel.BoardDefinition addPlaceholderBoard(String rawId, String placeholder, String title) throws IOException {
        String id = rawId != null && !rawId.isBlank()
                ? PresetManager.sanitizeId(rawId)
                : PresetManager.sanitizeId(placeholder.replace("%", "").replace("statistic_", "top_"));
        String cleanTitle = (title != null && !title.isBlank())
                ? title
                : id.replace('_', ' ').toUpperCase(Locale.ROOT);

        String yaml = """
                config-version: 1
                enabled: true
                source: "placeholder"
                placeholder: "%s"
                title: "%s"
                subtitle: "&7Top 10 Leaderboard"
                title-color: "#E62228"
                value-color: "#FFD263"
                header-icon: ""
                header-item: "NETHERITE_SWORD"
                header-item-scale: 1.0
                header-item-yaw: 10.0
                header-item-pitch: 4.0
                header-item-roll: 0.0
                icon: ""
                icon-width: 10
                format: "number"
                value-suffix: ""
                sorting: "descending"
                minimum-value: 0.0
                duration-seconds: 15
                theme:
                  preset: "crimson"
                """.formatted(placeholder, cleanTitle);

        storage.saveRawWithBackup(getBoardFile(id), yaml);
        YamlConfiguration parsed = storage.loadCommentPreserving(getBoardFile(id));
        LeaderboardModel.BoardDefinition def = LeaderboardModel.parseBoard(id, parsed);
        boards.put(id, def);

        LeaderboardModel.DisplayDefinition main = displays.get("main");
        if (main != null && !main.rotation().contains(id)) {
            main.rotation().add(id);
            saveDisplaysToDisk();
        }
        scanBoard(def);
        return def;
    }

    public LeaderboardModel.DisplayDefinition createDisplay(String rawId, Location loc, List<String> boardIds) throws IOException {
        String id = PresetManager.sanitizeId(rawId);
        List<String> rot = (boardIds != null && !boardIds.isEmpty())
                ? new ArrayList<>(boardIds)
                : new ArrayList<>(boards.keySet());
        float yaw = Math3D.faceViewerYaw(loc.getYaw());
        LeaderboardModel.DisplayDefinition def = new LeaderboardModel.DisplayDefinition(
                id, true, loc.getWorld().getName(),
                round2(loc.getX()), round2(loc.getY() + 1.5), round2(loc.getZ()),
                round2f(yaw), 0.0f, 1.0f, 32.0, rot,
                LeaderboardModel.LayoutConfig.DEFAULT,
                LeaderboardModel.InspectConfig.DEFAULT
        );
        displays.put(id, def);
        saveDisplaysToDisk();
        return def;
    }

    public String removeDisplayOrBoard(String rawId) throws IOException {
        String key = rawId.toLowerCase(Locale.ROOT);
        if (displays.remove(key) != null) {
            saveDisplaysToDisk();
            return "display";
        }
        if (boards.remove(key) != null) {
            File f = getBoardFile(key);
            if (f.isFile()) {
                storage.createBackup(f);
                Files.deleteIfExists(f.toPath());
            }
            for (LeaderboardModel.DisplayDefinition d : displays.values()) {
                d.rotation().removeIf(b -> b.equalsIgnoreCase(key));
            }
            rankedCache.remove(key);
            rememberedScores.remove(key);
            boardValuesDirty = true;
            saveDisplaysToDisk();
            return "board";
        }
        return null;
    }

    public LeaderboardModel.DisplayDefinition pullDisplay(String displayId, Player player, double distance) throws IOException {
        LeaderboardModel.DisplayDefinition def = getOrDefaultDisplay(displayId);
        if (def == null) return null;
        Location loc = player.getLocation();
        double yawRad = Math.toRadians(loc.getYaw());
        Vector forward = new Vector(-Math.sin(yawRad), 0, Math.cos(yawRad)).normalize();
        def.setPosition(
                loc.getWorld().getName(),
                round2(loc.getX() + forward.getX() * distance),
                round2(loc.getY() + 1.85),
                round2(loc.getZ() + forward.getZ() * distance)
        );
        def.setAngles(round2f(Math3D.faceViewerYaw(loc.getYaw())), 0.0f);
        def.setAutoStart(true);
        saveDisplaysToDisk();
        return def;
    }

    public LeaderboardModel.DisplayDefinition pinInspectLocation(String displayId, Player player) throws IOException {
        LeaderboardModel.DisplayDefinition def = getOrDefaultDisplay(displayId);
        if (def == null) return null;
        Location loc = player.getLocation();
        double yawRad = Math.toRadians(loc.getYaw());
        Vector forward = new Vector(-Math.sin(yawRad), 0, Math.cos(yawRad)).normalize();
        def.setInspect(new LeaderboardModel.InspectConfig(
                LeaderboardModel.InspectMode.FIXED,
                loc.getWorld().getName(),
                round2(loc.getX() + forward.getX() * 4.2),
                round2(loc.getY() + 0.05),
                round2(loc.getZ() + forward.getZ() * 4.2),
                round2f(Math3D.faceViewerYaw(loc.getYaw())),
                0.0f
        ));
        saveDisplaysToDisk();
        return def;
    }

    public void setCustomScore(String boardId, String playerName, double value) throws IOException {
        String key = boardId.toLowerCase(Locale.ROOT);
        customScores.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(playerName, value);
        saveDisplaysToDisk();
        LeaderboardModel.BoardDefinition b = boards.get(key);
        if (b != null) scanBoard(b);
    }

    public boolean resetBoardMemory(String boardId) {
        String key = boardId.toLowerCase(Locale.ROOT);
        LeaderboardModel.BoardDefinition b = boards.get(key);
        if (b == null) return false;
        rememberedScores.remove(key);
        rankedCache.remove(key);
        lastScanMs.remove(key);
        boardValuesDirty = true;
        saveRememberedScoresIfDirty();
        scanBoard(b);
        return true;
    }

    public void saveDisplaysToDisk() throws IOException {
        YamlConfiguration cfg = storage.loadCommentPreserving(getMainFile());
        cfg.set("config-version", 2);
        cfg.set("displays", null);
        for (LeaderboardModel.DisplayDefinition d : displays.values()) {
            String base = "displays/" + d.id();
            cfg.set(base + "/auto-start", d.autoStart());
            cfg.set(base + "/world", d.world());
            cfg.set(base + "/x", round2(d.x()));
            cfg.set(base + "/y", round2(d.y()));
            cfg.set(base + "/z", round2(d.z()));
            cfg.set(base + "/yaw", round2f(d.yaw()));
            cfg.set(base + "/pitch", round2f(d.pitch()));
            cfg.set(base + "/scale", round2f(d.scale()));
            cfg.set(base + "/view-distance", d.viewDistance());
            cfg.set(base + "/rotation", d.rotation());
            cfg.set(base + "/layout/preset", d.layout().preset().yamlName());
            cfg.set(base + "/layout/rows", d.layout().rows());
            cfg.set(base + "/layout/show-medallion", d.layout().showMedallion());
            cfg.set(base + "/layout/show-stripes", d.layout().showStripes());
            cfg.set(base + "/layout/show-header", d.layout().showHeader());
            cfg.set(base + "/layout/auto-height", d.layout().autoHeight());
            cfg.set(base + "/inspect/mode", d.inspect().mode().yamlName());
            cfg.set(base + "/inspect/world", d.inspect().world());
            cfg.set(base + "/inspect/x", round2(d.inspect().x()));
            cfg.set(base + "/inspect/y", round2(d.inspect().y()));
            cfg.set(base + "/inspect/z", round2(d.inspect().z()));
            cfg.set(base + "/inspect/yaw", round2f(d.inspect().yaw()));
            cfg.set(base + "/inspect/pitch", round2f(d.inspect().pitch()));
        }
        cfg.set("custom-scores", null);
        for (var e : customScores.entrySet()) {
            for (var pe : e.getValue().entrySet()) {
                cfg.set("custom-scores/" + e.getKey() + "/" + pe.getKey(), pe.getValue());
            }
        }
        storage.saveWithBackup(getMainFile(), cfg);
    }

    public LeaderboardModel.DisplayDefinition getOrDefaultDisplay(String id) {
        if (id == null || id.isBlank()) {
            LeaderboardModel.DisplayDefinition main = displays.get("main");
            return main != null ? main : displays.values().stream().findFirst().orElse(null);
        }
        return displays.get(id.toLowerCase(Locale.ROOT));
    }

    public LeaderboardModel.BoardDefinition getBoard(String id) {
        return id == null ? null : boards.get(id.toLowerCase(Locale.ROOT));
    }

    public List<LeaderboardModel.RankedEntry> getRankedEntries(String boardId) {
        return rankedCache.getOrDefault(boardId.toLowerCase(Locale.ROOT), List.of());
    }

    public Collection<LeaderboardModel.BoardDefinition> allBoards() { return Collections.unmodifiableCollection(boards.values()); }
    public Collection<LeaderboardModel.DisplayDefinition> allDisplays() { return Collections.unmodifiableCollection(displays.values()); }
    public Map<String, LeaderboardModel.ThemePalette> allThemes() { return Collections.unmodifiableMap(themes); }
    public boolean isShowEmptyFillerRows() { return showEmptyFillerRows; }
    public int getCacheSeconds() { return cacheSeconds; }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static float round2f(float v) { return Math.round(v * 100.0f) / 100.0f; }
}
