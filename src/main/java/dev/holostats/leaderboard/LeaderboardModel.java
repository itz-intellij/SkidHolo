package dev.holostats.leaderboard;

import dev.holostats.util.ColorUtil;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class LeaderboardModel {

    public enum BoardSource {
        PLACEHOLDER, STATISTIC, CUSTOM;

        public static BoardSource parse(String raw) {
            if (raw == null) return PLACEHOLDER;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "statistic", "stat" -> STATISTIC;
                case "custom", "manual" -> CUSTOM;
                default -> PLACEHOLDER;
            };
        }

        public String yamlName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum LayoutPreset {
        GLASS, MINIMAL, COMPACT, PODIUM, PANEL;

        public static LayoutPreset parse(String raw) {
            if (raw == null) return GLASS;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "minimal" -> MINIMAL;
                case "compact" -> COMPACT;
                case "podium" -> PODIUM;
                case "panel" -> PANEL;
                default -> GLASS;
            };
        }

        public String yamlName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum InspectMode {
        VIEWER, FIXED, OFF;

        public static InspectMode parse(String raw) {
            if (raw == null) return VIEWER;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "fixed" -> FIXED;
                case "off", "none", "disabled" -> OFF;
                default -> VIEWER;
            };
        }

        public String yamlName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record ThemePalette(
            String id,
            int outerColor,
            int innerColor,
            int headerColor,
            int accentColor,
            int trackColor,
            int fillColor,
            int rank1Color,
            int rank2Color,
            int rank3Color,
            int rowColor,
            int hoverColor,
            String titleColorHex,
            String valueColorHex
    ) {
        public static final ThemePalette DEFAULT_CRIMSON = new ThemePalette(
                "crimson",
                0xF008080C, 0xEA101117, 0xF21A1B22, 0xFFE62228,
                0xFF34323E, 0xFFE62228,
                0xE82A2516, 0xE81D222B, 0xE8261B15, 0xE2101117,
                0x4CE62228,
                "#E62228", "#FFD263"
        );

        public static ThemePalette fromSection(String id, ConfigurationSection s, ThemePalette base) {
            if (s == null) return base;
            return new ThemePalette(
                    id,
                    ColorUtil.parseArgb(s.getString("outer-color"), base.outerColor),
                    ColorUtil.parseArgb(s.getString("inner-color"), base.innerColor),
                    ColorUtil.parseArgb(s.getString("header-color"), base.headerColor),
                    ColorUtil.parseArgb(s.getString("accent-color"), base.accentColor),
                    ColorUtil.parseArgb(s.getString("track-color"), base.trackColor),
                    ColorUtil.parseArgb(s.getString("fill-color"), base.fillColor),
                    ColorUtil.parseArgb(s.getString("rank1-color"), base.rank1Color),
                    ColorUtil.parseArgb(s.getString("rank2-color"), base.rank2Color),
                    ColorUtil.parseArgb(s.getString("rank3-color"), base.rank3Color),
                    ColorUtil.parseArgb(s.getString("row-color"), base.rowColor),
                    ColorUtil.parseArgb(s.getString("hover-color"), base.hoverColor),
                    s.getString("title-color", base.titleColorHex),
                    s.getString("value-color", base.valueColorHex)
            );
        }

        public ThemePalette withInlineOverrides(Map<String, String> overrides) {
            if (overrides == null || overrides.isEmpty()) return this;
            return new ThemePalette(
                    id,
                    ColorUtil.parseArgb(overrides.get("outer-color"), outerColor),
                    ColorUtil.parseArgb(overrides.get("inner-color"), innerColor),
                    ColorUtil.parseArgb(overrides.get("header-color"), headerColor),
                    ColorUtil.parseArgb(overrides.get("accent-color"), accentColor),
                    ColorUtil.parseArgb(overrides.get("track-color"), trackColor),
                    ColorUtil.parseArgb(overrides.get("fill-color"), fillColor),
                    ColorUtil.parseArgb(overrides.get("rank1-color"), rank1Color),
                    ColorUtil.parseArgb(overrides.get("rank2-color"), rank2Color),
                    ColorUtil.parseArgb(overrides.get("rank3-color"), rank3Color),
                    ColorUtil.parseArgb(overrides.get("row-color"), rowColor),
                    ColorUtil.parseArgb(overrides.get("hover-color"), hoverColor),
                    overrides.getOrDefault("title-color", titleColorHex),
                    overrides.getOrDefault("value-color", valueColorHex)
            );
        }
    }

    public record BoardDefinition(
            String id,
            boolean enabled,
            BoardSource source,
            String placeholder,
            String statistic,
            String title,
            String subtitle,
            String titleColor,
            String valueColor,
            String headerIcon,
            String headerItem,
            float headerItemScale,
            float headerItemYaw,
            float headerItemPitch,
            float headerItemRoll,
            String icon,
            int iconWidth,
            String format,
            String valueSuffix,
            String sorting,
            double minimumValue,
            int durationSeconds,
            String themePreset,
            Map<String, String> themeOverrides
    ) {
        public boolean isAscending() {
            return "ascending".equalsIgnoreCase(sorting);
        }

        public boolean isTimeFormat() {
            return "time".equalsIgnoreCase(format);
        }

        public String formatScore(double score) {
            String base = isTimeFormat()
                    ? ColorUtil.formatDurationSeconds(Math.round(score))
                    : ColorUtil.formatNumber(score);
            return (valueSuffix != null && !valueSuffix.isEmpty()) ? base + valueSuffix : base;
        }
    }

    public record LayoutConfig(
            LayoutPreset preset,
            int rows,
            boolean showMedallion,
            boolean showStripes,
            boolean showHeader,
            boolean autoHeight
    ) {
        public static final LayoutConfig DEFAULT = new LayoutConfig(LayoutPreset.GLASS, 10, true, true, true, false);

        public static LayoutConfig fromSection(ConfigurationSection s) {
            if (s == null) return DEFAULT;
            return new LayoutConfig(
                    LayoutPreset.parse(s.getString("preset", "glass")),
                    Math.max(1, Math.min(10, s.getInt("rows", 10))),
                    s.getBoolean("show-medallion", true),
                    s.getBoolean("show-stripes", true),
                    s.getBoolean("show-header", true),
                    s.getBoolean("auto-height", false)
            );
        }
    }

    public record InspectConfig(
            InspectMode mode,
            String world,
            double x,
            double y,
            double z,
            float yaw,
            float pitch
    ) {
        public static final InspectConfig DEFAULT = new InspectConfig(InspectMode.VIEWER, "world", 0.5, 70.0, 0.5, 0.0f, 0.0f);

        public static InspectConfig fromSection(ConfigurationSection s) {
            if (s == null) return DEFAULT;
            return new InspectConfig(
                    InspectMode.parse(s.getString("mode", "viewer")),
                    s.getString("world", "world"),
                    s.getDouble("x", 0.5),
                    s.getDouble("y", 70.0),
                    s.getDouble("z", 0.5),
                    (float) s.getDouble("yaw", 0.0),
                    (float) s.getDouble("pitch", 0.0)
            );
        }
    }

    public static final class DisplayDefinition {
        private final String id;
        private boolean autoStart;
        private String world;
        private double x;
        private double y;
        private double z;
        private float yaw;
        private float pitch;
        private float scale;
        private double viewDistance;
        private List<String> rotation;
        private LayoutConfig layout;
        private InspectConfig inspect;

        public DisplayDefinition(String id, boolean autoStart, String world, double x, double y, double z,
                                 float yaw, float pitch, float scale, double viewDistance,
                                 List<String> rotation, LayoutConfig layout, InspectConfig inspect) {
            this.id = id;
            this.autoStart = autoStart;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.scale = scale;
            this.viewDistance = viewDistance;
            this.rotation = new ArrayList<>(rotation);
            this.layout = layout;
            this.inspect = inspect;
        }

        public String id() { return id; }
        public boolean autoStart() { return autoStart; }
        public void setAutoStart(boolean v) { this.autoStart = v; }
        public String world() { return world; }
        public void setWorld(String w) { this.world = w; }
        public double x() { return x; }
        public double y() { return y; }
        public double z() { return z; }
        public void setPosition(String w, double x, double y, double z) {
            this.world = w; this.x = x; this.y = y; this.z = z;
        }
        public float yaw() { return yaw; }
        public float pitch() { return pitch; }
        public void setAngles(float yaw, float pitch) { this.yaw = yaw; this.pitch = pitch; }
        public float scale() { return scale; }
        public void setScale(float scale) { this.scale = Math.max(0.25f, Math.min(5.0f, scale)); }
        public double viewDistance() { return viewDistance; }
        public List<String> rotation() { return rotation; }
        public LayoutConfig layout() { return layout; }
        public void setLayout(LayoutConfig layout) { this.layout = layout; }
        public InspectConfig inspect() { return inspect; }
        public void setInspect(InspectConfig inspect) { this.inspect = inspect; }
    }

    public record RankedEntry(int rank, UUID uuid, String playerName, double score, String formattedValue) {}

    public static BoardDefinition parseBoard(String id, ConfigurationSection s) {
        String themePreset = "";
        Map<String, String> overrides = new LinkedHashMap<>();
        ConfigurationSection themeSec = s.getConfigurationSection("theme");
        if (themeSec != null) {
            themePreset = themeSec.getString("preset", "");
            for (String k : themeSec.getKeys(false)) {
                if (!k.equalsIgnoreCase("preset")) {
                    overrides.put(k, themeSec.getString(k, ""));
                }
            }
        } else if (s.isString("theme")) {
            themePreset = s.getString("theme", "");
        }

        return new BoardDefinition(
                id,
                s.getBoolean("enabled", true),
                BoardSource.parse(s.getString("source", "placeholder")),
                s.getString("placeholder", ""),
                s.getString("statistic", ""),
                s.getString("title", id.toUpperCase(Locale.ROOT)),
                s.getString("subtitle", ""),
                s.getString("title-color", "#E62228"),
                s.getString("value-color", "#FFD263"),
                s.getString("header-icon", ""),
                s.getString("header-item", ""),
                (float) s.getDouble("header-item-scale", 1.0),
                (float) s.getDouble("header-item-yaw", 10.0),
                (float) s.getDouble("header-item-pitch", 4.0),
                (float) s.getDouble("header-item-roll", 0.0),
                s.getString("icon", ""),
                s.getInt("icon-width", 10),
                s.getString("format", "number"),
                s.getString("value-suffix", ""),
                s.getString("sorting", "descending"),
                s.getDouble("minimum-value", 0.0),
                Math.max(3, s.getInt("duration-seconds", 15)),
                themePreset,
                overrides
        );
    }
}
