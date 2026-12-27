package dev.holostats.preset;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
public final class PresetModel {
    public enum ElementType {
        PANEL, TEXT, BUTTON, ITEM, STATUE, PEDESTAL, CARD, CAROUSEL, TABS;
        public static ElementType parse(String raw) {
            if (raw == null) return TEXT;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "panel", "frame" -> PANEL;
                case "text" -> TEXT;
                case "button" -> BUTTON;
                case "item" -> ITEM;
                case "statue", "npc" -> STATUE;
                case "pedestal" -> PEDESTAL;
                case "card" -> CARD;
                case "carousel" -> CAROUSEL;
                case "tabs", "tab_bar", "tabbar" -> TABS;
                default -> TEXT;
            };
        }
        public String yamlName() {
            return switch (this) {
                case PANEL -> "panel";
                case TEXT -> "text";
                case BUTTON -> "button";
                case ITEM -> "item";
                case STATUE -> "statue";
                case PEDESTAL -> "pedestal";
                case CARD -> "card";
                case CAROUSEL -> "carousel";
                case TABS -> "tab_bar";
            };
        }
    }

    public record Vec3(double x, double y, double z) {
        public static final Vec3 ZERO = new Vec3(0, 0, 0);

        public static Vec3 fromSection(ConfigurationSection sec, String key, Vec3 def) {
            if (sec == null) return def;
            ConfigurationSection sub = sec.getConfigurationSection(key);
            if (sub != null) {
                return new Vec3(
                        sub.getDouble("x", def.x),
                        sub.getDouble("y", def.y),
                        sub.getDouble("z", def.z)
                );
            }
            List<Double> list = sec.getDoubleList(key);
            if (list.size() >= 3) {
                return new Vec3(list.get(0), list.get(1), list.get(2));
            }
            return def;
        }
    }

    public record KeyframeSpec(int tick, Vec3 offset, Vec3 rotation, double scale, String easing) {}

    public record AnimationSpec(
            String enter,
            String exit,
            int enterDelay,
            int enterTicks,
            String motionPreset,
            double motionSpeed,
            double motionAmount,
            String switchAnim,
            int switchTicks,
            List<KeyframeSpec> keyframes
    ) {
        public static AnimationSpec fromSection(ConfigurationSection sec) {
            if (sec == null) {
                return new AnimationSpec("none", "mirror", 0, 10, "none", 1.0, 1.0, "none", 6, List.of());
            }
            String enter = sec.getString("enter", "none");
            String exit = sec.getString("exit", "mirror");
            int enterDelay = Math.max(0, sec.getInt("enter-delay", 0));
            int enterTicks = Math.max(2, Math.min(60, sec.getInt("enter-ticks", 10)));
            String motionPreset = "none";
            List<KeyframeSpec> keyframes = new ArrayList<>();
            ConfigurationSection motionSec = sec.getConfigurationSection("motion");
            if (motionSec != null) {
                motionPreset = motionSec.getString("preset", "none");
                List<Map<?, ?>> kfList = motionSec.getMapList("keyframes");
                for (Map<?, ?> m : kfList) {
                    int tick = toInt(m.get("tick"), 0);
                    Vec3 off = mapVec(m.get("offset"), Vec3.ZERO);
                    Vec3 rot = mapVec(m.get("rotation"), Vec3.ZERO);
                    double sc = toDouble(m.get("scale"), 1.0);
                    String easing = m.get("easing") != null ? m.get("easing").toString() : "linear";
                    keyframes.add(new KeyframeSpec(tick, off, rot, sc, easing));
                }
            } else if (sec.isString("motion")) {
                motionPreset = sec.getString("motion", "none");
            }
            double motionSpeed = Math.max(0.1, Math.min(4.0, sec.getDouble("motion-speed", 1.0)));
            double motionAmount = Math.max(0.0, Math.min(3.0, sec.getDouble("motion-amount", 1.0)));
            String switchAnim = sec.getString("switch", "none");
            int switchTicks = Math.max(2, Math.min(40, sec.getInt("switch-ticks", 6)));
            return new AnimationSpec(enter, exit, enterDelay, enterTicks, motionPreset, motionSpeed, motionAmount, switchAnim, switchTicks, keyframes);
        }
    }

    public record LineSpec(String text, double yOffset, double zOffset, float scale, boolean progressBar, String progressPlaceholder, double progressMax) {}

    public record PanelStatSpec(String label, String icon, String color, String valuePattern, Map<String, String> pageValues) {
        public String resolvePattern(String kitId, int page) {
            if (pageValues != null && !pageValues.isEmpty()) {
                String exact = kitId + ":" + page;
                if (pageValues.containsKey(exact)) return pageValues.get(exact);
                String wild = "*:" + page;
                if (pageValues.containsKey(wild)) return pageValues.get(wild);
                String pKey = "page_" + page;
                if (pageValues.containsKey(pKey)) return pageValues.get(pKey);
                if (kitId != null && !kitId.isEmpty() && pageValues.containsKey(kitId)) return pageValues.get(kitId);
            }
            return valuePattern != null ? valuePattern : "";
        }
    }

    public record IconSpec(
            boolean enabled,
            String material,
            int customModelData,
            boolean enchanted,
            Vec3 offset,
            float scale,
            float rotYaw,
            float rotPitch,
            float rotRoll,
            String displayTransform
    ) {
        public static IconSpec fromSection(ConfigurationSection sec) {
            if (sec == null) {
                return new IconSpec(false, "DIAMOND_SWORD", 0, false, new Vec3(-0.45, 0, 0.024), 0.36f, 0, 0, 0, "FIXED");
            }
            boolean enabled = sec.getBoolean("enabled", true);
            String mat = sec.getString("material", "DIAMOND_SWORD");
            int cmd = sec.getInt("custom-model-data", 0);
            boolean ench = sec.getBoolean("enchanted", false);
            Vec3 off = Vec3.fromSection(sec, "offset", new Vec3(-0.45, 0.0, 0.024));
            float sc = (float) sec.getDouble("scale", 0.36);
            float ry = 0, rp = 0, rr = 0;
            ConfigurationSection rot = sec.getConfigurationSection("rotation");
            if (rot != null) {
                ry = (float) rot.getDouble("yaw", 0.0);
                rp = (float) rot.getDouble("pitch", 0.0);
                rr = (float) rot.getDouble("roll", 0.0);
            }
            String transform = sec.getString("transform", "FIXED");
            return new IconSpec(enabled, mat, cmd, ench, off, sc, ry, rp, rr, transform);
        }
    }

    public record CarouselEntry(String id, String name, String material, String fallbackMaterial, int page, int customModelData, List<LineSpec> customLines) {}

    public record TabEntry(String id, String label, String subtitle, String material, int customModelData, List<LineSpec> customLines) {}

    public record ElementSpec(
            String id,
            ElementType type,
            int wave,
            Vec3 offset,
            float yawAngle,
            float pitchAngle,
            float rollAngle,
            float scale,
            float width,
            float height,
            float depth,
            AnimationSpec animation,

            String text,
            int lineWidth,
            boolean shadow,
            String background,
            String hoverBackground,
            String outerColor,
            String innerColor,
            boolean topStripe,
            String stripeColor,
            boolean checkerboard,
            String label,
            String hoverLabel,
            String action,
            String title,
            String subtitle,
            String selectedTitle,
            String accentColor,
            String footer,

            List<LineSpec> lines,
            List<LineSpec> selectedViewLines,
            List<PanelStatSpec> panelStats,
            String value,
            String valuePattern,
            Map<String, String> values,
            IconSpec icon,
            boolean borderEnabled,
            String borderColor,
            float borderThickness,
            boolean sideBarEnabled,
            String sideBarColor,
            float sideBarWidth,
            float sideBarGap,
            String sideBarSide,
            String titleIcon,
            String material,
            String skullOwner,
            int customModelData,
            boolean enchanted,
            String displayTransform,

            boolean lookAtViewer,
            float spinSpeed,
            Map<String, String> equipment,

            String baseBlock,
            String innerBlock,
            String trimBlock,
            String glowBlock,
            boolean flatBar,

            int maxPages,
            int itemsPerPage,
            double splitGap,
            double itemSpacing,
            double arcDepth,
            float itemScale,
            float selectedScale,
            boolean showArrows,
            Vec3 prevArrowOffset,
            Vec3 nextArrowOffset,
            float arrowScale,
            List<CarouselEntry> categories,
            double tabSpacing,
            String defaultTab,
            List<TabEntry> tabs,
            String tabStyle,
            float tabPillWidth,
            float tabPillHeight,
            String tabActiveBg,
            String tabInactiveBg,
            String tabHoverBg,
            String tabActiveTextColor,
            String tabInactiveTextColor,
            String tabActivePrefix,
            String tabInactivePrefix,
            float tabCurveYaw
    ) {}

    public record Preset(
            String id,
            String displayName,
            boolean allowEveryone,
            Map<String, String> themeOverrides,
            Map<String, ElementSpec> elements
    ) {}

    public static Preset fromYaml(String fallbackId, YamlConfiguration cfg) {
        String id = cfg.getString("id", fallbackId);
        String displayName = cfg.getString("display-name", capitalize(id));
        boolean allowEveryone = cfg.getBoolean("allow-everyone", true);

        Map<String, String> themeOverrides = new LinkedHashMap<>();
        ConfigurationSection themeSec = cfg.getConfigurationSection("theme-overrides");
        if (themeSec != null) {
            for (String k : themeSec.getKeys(false)) {
                themeOverrides.put(k, themeSec.getString(k, ""));
            }
        }

        Map<String, ElementSpec> elements = new LinkedHashMap<>();
        ConfigurationSection elSec = cfg.getConfigurationSection("elements");
        if (elSec != null) {
            for (String elId : elSec.getKeys(false)) {
                ConfigurationSection s = elSec.getConfigurationSection(elId);
                if (s == null) continue;
                elements.put(elId, parseElement(elId, s));
            }
        }
        return new Preset(id, displayName, allowEveryone, themeOverrides, elements);
    }

    private static ElementSpec parseElement(String id, ConfigurationSection s) {
        ElementType type = ElementType.parse(s.getString("type", "text"));
        int wave = Math.max(1, Math.min(4, s.getInt("wave", defaultWave(type))));
        Vec3 offset = Vec3.fromSection(s, "offset", Vec3.ZERO);
        float yawAngle = (float) s.getDouble("yaw-angle", s.getDouble("yaw", 0.0));
        float pitchAngle = (float) s.getDouble("pitch-angle", s.getDouble("pitch", 0.0));
        float rollAngle = (float) s.getDouble("roll-angle", s.getDouble("roll", 0.0));
        float scale = (float) s.getDouble("scale", 1.0);
        float width = (float) s.getDouble("width", type == ElementType.CARD ? 1.56 : (type == ElementType.BUTTON ? 0.5 : 1.8));
        float height = (float) s.getDouble("height", type == ElementType.CARD ? 0.54 : (type == ElementType.BUTTON ? 0.36 : 2.0));
        float depth = (float) s.getDouble("depth", 0.9);
        AnimationSpec anim = AnimationSpec.fromSection(s);

        List<LineSpec> lines = parseLines(s.getMapList("lines"));
        List<LineSpec> selectedLines = parseLines(s.getMapList("selected-view-lines"));

        List<PanelStatSpec> stats = new ArrayList<>();
        for (Map<?, ?> m : s.getMapList("stats")) {
            String label = str(m.get("label"), "");
            String icon = str(m.get("icon"), "");
            String color = str(m.get("color"), "#6AD8D8");
            String vp = str(m.get("value-pattern"), "");
            Map<String, String> pv = new LinkedHashMap<>();
            if (m.get("page-values") instanceof Map<?, ?> rawPv) {
                for (var e : rawPv.entrySet()) {
                    pv.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
            }
            stats.add(new PanelStatSpec(label, icon, color, vp, pv));
        }

        Map<String, String> values = new LinkedHashMap<>();
        ConfigurationSection valSec = s.getConfigurationSection("values");
        if (valSec != null) {
            for (String k : valSec.getKeys(false)) {
                values.put(k, valSec.getString(k, ""));
            }
        }

        IconSpec icon = IconSpec.fromSection(s.getConfigurationSection("icon"));

        Map<String, String> equipment = new LinkedHashMap<>();
        ConfigurationSection eqSec = s.getConfigurationSection("equipment");
        if (eqSec != null) {
            for (String slot : eqSec.getKeys(false)) {
                String item = eqSec.getString(slot, "");
                if (!item.isBlank()) equipment.put(slot.toLowerCase(Locale.ROOT), item);
            }
        }

        List<CarouselEntry> categories = new ArrayList<>();
        ConfigurationSection catSec = s.getConfigurationSection("categories");
        if (catSec == null) catSec = s.getConfigurationSection("entries");
        if (catSec != null) {
            for (String k : catSec.getKeys(false)) {
                ConfigurationSection c = catSec.getConfigurationSection(k);
                if (c == null) continue;
                categories.add(new CarouselEntry(
                        k,
                        c.getString("name", k.toUpperCase(Locale.ROOT)),
                        c.getString("material", "DIAMOND_SWORD"),
                        c.getString("fallback-material", "DIAMOND_SWORD"),
                        Math.max(1, c.getInt("page", 1)),
                        c.getInt("custom-model-data", 0),
                        parseLines(c.getMapList("lines"))
                ));
            }
        }

        List<TabEntry> tabs = new ArrayList<>();
        ConfigurationSection tabSec = s.getConfigurationSection("tabs");
        if (tabSec != null) {
            for (String k : tabSec.getKeys(false)) {
                ConfigurationSection t = tabSec.getConfigurationSection(k);
                if (t == null) continue;
                tabs.add(new TabEntry(
                        k,
                        t.getString("label", k.toUpperCase(Locale.ROOT)),
                        t.getString("subtitle", t.getString("label", k)),
                        t.getString("material", "NETHER_STAR"),
                        t.getInt("custom-model-data", 0),
                        parseLines(t.getMapList("lines"))
                ));
            }
        }

        return new ElementSpec(
                id,
                type,
                wave,
                offset,
                yawAngle,
                pitchAngle,
                rollAngle,
                scale,
                width,
                height,
                depth,
                anim,
                s.getString("text", ""),
                s.getInt("line-width", 220),
                s.getBoolean("shadow", true),
                s.getString("background", type == ElementType.CARD ? "#EE0B0B10" : "#00000000"),
                s.getString("hover-background", "#44E62228"),
                s.getString("outer-color", "{panel-outer}"),
                s.getString("inner-color", "{panel-inner}"),
                s.getBoolean("top-stripe", true),
                s.getString("stripe-color", "{accent}"),
                s.getBoolean("checkerboard", false),
                s.getString("label", ""),
                s.getString("hover-label", ""),
                s.getString("action", ""),
                s.getString("title", ""),
                s.getString("subtitle", ""),
                s.getString("selected-title", ""),
                s.getString("accent-color", "{accent}"),
                s.getString("footer", ""),
                lines,
                selectedLines,
                stats,
                s.getString("value", ""),
                s.getString("value-pattern", ""),
                values,
                icon,
                s.getBoolean("border-enabled", false),
                s.getString("border-color", "#FF2D9CFF"),
                (float) s.getDouble("border-thickness", 0.045),
                s.getBoolean("side-bar-enabled", false),
                s.getString("side-bar-color", s.getString("border-color", "#FF2D9CFF")),
                (float) s.getDouble("side-bar-width", 0.055),
                (float) s.getDouble("side-bar-gap", 0.13),
                s.getString("side-bar-side", "left"),
                s.getString("title-icon", ""),
                s.getString("material", "DIAMOND_SWORD"),
                s.getString("skull-owner", ""),
                s.getInt("custom-model-data", 0),
                s.getBoolean("enchanted", s.getBoolean("glow", false)),
                s.getString("display-transform", "FIXED"),
                s.getBoolean("look-at-viewer", true),
                (float) s.getDouble("spin-speed", 0.0),
                equipment,
                s.getString("base-block", "BLACK_CONCRETE"),
                s.getString("inner-block", "OBSIDIAN"),
                s.getString("trim-block", "RED_CONCRETE"),
                s.getString("glow-block", "REDSTONE_BLOCK"),
                s.getBoolean("flat-bar", true),
                Math.max(1, s.getInt("max-pages", 2)),
                Math.max(1, s.getInt("items-per-page", 6)),
                s.getDouble("split-gap", 1.25),
                s.getDouble("item-spacing", 0.62),
                s.getDouble("arc-depth", 0.16),
                (float) s.getDouble("item-scale", 0.45),
                (float) s.getDouble("selected-scale", s.getDouble("active-scale", 0.62)),
                s.getBoolean("show-arrows", false),
                Vec3.fromSection(s, "prev-arrow-offset", new Vec3(-0.82, 0.22, 0.10)),
                Vec3.fromSection(s, "next-arrow-offset", new Vec3(0.82, 0.22, 0.10)),
                (float) s.getDouble("arrow-scale", 1.05),
                categories,
                s.getDouble("spacing", 0.78),
                s.getString("default-tab", tabs.isEmpty() ? "daily" : tabs.get(0).id()),
                tabs,
                s.getString("style", "item"),
                (float) s.getDouble("pill-width", 0.90),
                (float) s.getDouble("pill-height", 0.30),
                s.getString("active-bg", "#F22D9CFF"),
                s.getString("inactive-bg", "#EE131922"),
                s.getString("hover-bg", "#EE1D2A3A"),
                s.getString("active-text-color", "#0A1420"),
                s.getString("inactive-text-color", "#8E98A8"),
                s.getString("active-prefix", "✓ "),
                s.getString("inactive-prefix", "✦ "),
                (float) s.getDouble("curve-yaw", 16.0)
        );
    }

    private static List<LineSpec> parseLines(List<Map<?, ?>> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        List<LineSpec> out = new ArrayList<>();
        for (Map<?, ?> m : raw) {
            out.add(new LineSpec(
                    str(m.get("text"), ""),
                    toDouble(m.get("y-offset"), 0.0),
                    toDouble(m.get("z-offset"), 0.03),
                    (float) toDouble(m.get("scale"), 0.85),
                    Boolean.TRUE.equals(m.get("progress-bar")),
                    str(m.get("progress-placeholder"), ""),
                    toDouble(m.get("progress-max"), 100.0)
            ));
        }
        return out;
    }

    private static int defaultWave(ElementType type) {
        return switch (type) {
            case TEXT, BUTTON -> 1;
            case STATUE, PEDESTAL -> 2;
            case PANEL, CARD, ITEM -> 3;
            case CAROUSEL, TABS -> 4;
        };
    }

    private static String str(Object o, String def) {
        return o != null ? o.toString() : def;
    }

    private static int toInt(Object o, int def) {
        if (o instanceof Number n) return n.intValue();
        if (o != null) {
            try { return Integer.parseInt(o.toString().trim()); } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    private static double toDouble(Object o, double def) {
        if (o instanceof Number n) return n.doubleValue();
        if (o != null) {
            try { return Double.parseDouble(o.toString().trim()); } catch (NumberFormatException ignored) {}
        }
        return def;
    }

    private static Vec3 mapVec(Object o, Vec3 def) {
        if (o instanceof Map<?, ?> m) {
            return new Vec3(toDouble(m.get("x"), def.x), toDouble(m.get("y"), def.y), toDouble(m.get("z"), def.z));
        }
        return def;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "Preset";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
