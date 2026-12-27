package dev.holostats.util;

import dev.holostats.config.ConfigManager;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
public final class TextProcessor {
    private static final Pattern PERCENT_TOKEN = Pattern.compile("%[^%\\s]+%");
    private static final boolean SUPPORTS_OBJECT_COMPONENTS = detectObjectComponents();

    private final ConfigManager config;
    private final SkinService skinService;
    private final boolean papiPresent;

    public TextProcessor(ConfigManager config, SkinService skinService) {
        this.config = config;
        this.skinService = skinService;
        this.papiPresent = Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null;
    }

    private static boolean detectObjectComponents() {
        try {
            Class.forName("net.kyori.adventure.text.object.ObjectContents");

            String mc = Bukkit.getMinecraftVersion();
            return isVersionAtLeast(mc, 1, 21, 9);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isVersionAtLeast(String version, int reqMajor, int reqMinor, int reqPatch) {
        if (version == null || version.isBlank()) return false;
        String clean = version.split("-")[0];
        String[] parts = clean.split("\\.");
        try {
            int major = parts.length > 0 ? Integer.parseInt(parts[0]) : 0;
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;

            if (major >= 26) return true;
            if (major != reqMajor) return major > reqMajor;
            if (minor != reqMinor) return minor > reqMinor;
            return patch >= reqPatch;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    public boolean supportsObjectComponents() {
        return SUPPORTS_OBJECT_COMPONENTS;
    }

    public boolean isPapiPresent() {
        return papiPresent;
    }

    public record Context(
            OfflinePlayer target,
            String categoryId,
            String categoryName,
            int page,
            int maxPage,
            String timeframeId,
            String timeframeLabel,
            String timeframeSubtitle,
            Map<String, String> themeOverrides
    ) {
        public static Context simple(OfflinePlayer target, Map<String, String> themeOverrides) {
            return new Context(target, "", "", 1, 1, "daily", "DAILY", "Today", themeOverrides);
        }
    }

    public String resolveString(String template, Context ctx) {
        if (template == null || template.isEmpty()) return "";
        String s = config.resolveThemeTokens(template, ctx != null ? ctx.themeOverrides() : null);

        if (ctx != null) {
            String targetName = ctx.target() != null && ctx.target().getName() != null
                    ? ctx.target().getName() : "Player";
            s = s.replace("%player_name%", targetName)
                    .replace("%category_name%", ctx.categoryName() != null ? ctx.categoryName() : "")
                    .replace("%category_id%", ctx.categoryId() != null ? ctx.categoryId() : "")
                    .replace("{category}", ctx.categoryId() != null ? ctx.categoryId() : "")
                    .replace("%page%", String.valueOf(ctx.page()))
                    .replace("%max_page%", String.valueOf(ctx.maxPage()))
                    .replace("{timeframe}", ctx.timeframeId() != null ? ctx.timeframeId() : "daily")
                    .replace("%timeframe%", ctx.timeframeId() != null ? ctx.timeframeId() : "daily")
                    .replace("%timeframe_label%", ctx.timeframeLabel() != null ? ctx.timeframeLabel() : "ALL TIME")
                    .replace("%timeframe_subtitle%", ctx.timeframeSubtitle() != null ? ctx.timeframeSubtitle() : "Today");

            if (s.contains("%holostats_status_badge%")) {
                boolean online = ctx.target() != null && ctx.target().isOnline();
                String badge = online
                        ? "<#55FF55>● ONLINE</#55FF55>"
                        : "<#FF5555>● OFFLINE</#FF5555>";
                s = s.replace("%holostats_status_badge%", badge);
            }
        }

        return resolvePlaceholders(s, ctx != null ? ctx.target() : null);
    }

    public String resolvePlaceholders(String input, OfflinePlayer target) {
        if (input == null || !input.contains("%")) return input;

        if (config.isDemoMode()) {
            String out = input;
            for (var e : config.getDemoValues().entrySet()) {
                out = out.replace(e.getKey(), e.getValue());
            }

            for (var e : config.getPlaceholderDefaults().entrySet()) {
                out = out.replace(e.getKey(), e.getValue());
            }
            return out;
        }

        String resolved = input;
        if (papiPresent && target != null) {
            try {
                resolved = PlaceholderAPI.setPlaceholders(target, resolved);
            } catch (Throwable ignored) {
            }
        }

        if (resolved.contains("%")) {
            Matcher m = PERCENT_TOKEN.matcher(resolved);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String token = m.group();
                String replacement = resolveBuiltInFallback(token, target);
                if (replacement == null) {
                    replacement = config.getPlaceholderDefaults().getOrDefault(token, token);
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            }
            m.appendTail(sb);
            resolved = sb.toString();
        }
        return resolved;
    }

    public double evaluateNumericPlaceholder(String placeholder, OfflinePlayer target) {
        if (placeholder == null || placeholder.isBlank()) return 0.0;
        String resolved = resolvePlaceholders(placeholder, target);
        if (resolved == null || resolved.isBlank() || resolved.equals(placeholder)) {
            return 0.0;
        }
        String stripped = ColorUtil.stripInvisibleCodes(resolved)
                .replace(",", "")
                .replace("$", "")
                .replace("%", "")
                .trim();
        try {
            return Double.parseDouble(stripped);
        } catch (NumberFormatException ignored) {

            return parseSuffixedNumber(stripped);
        }
    }

    private static double parseSuffixedNumber(String raw) {
        if (raw == null || raw.isEmpty()) return 0.0;
        String lower = raw.toLowerCase(Locale.ROOT);
        double mult = 1.0;
        if (lower.endsWith("k")) { mult = 1_000.0; lower = lower.substring(0, lower.length() - 1); }
        else if (lower.endsWith("m")) { mult = 1_000_000.0; lower = lower.substring(0, lower.length() - 1); }
        else if (lower.endsWith("b")) { mult = 1_000_000_000.0; lower = lower.substring(0, lower.length() - 1); }
        try {
            return Double.parseDouble(lower.trim()) * mult;
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private String resolveBuiltInFallback(String token, OfflinePlayer target) {
        if (target == null) return null;
        return switch (token.toLowerCase(Locale.ROOT)) {
            case "%statistic_player_kills%" -> ColorUtil.formatNumber(safeStat(target, Statistic.PLAYER_KILLS));
            case "%statistic_deaths%" -> ColorUtil.formatNumber(safeStat(target, Statistic.DEATHS));
            case "%statistic_mob_kills%" -> ColorUtil.formatNumber(safeStat(target, Statistic.MOB_KILLS));
            case "%statistic_time_played%" -> ColorUtil.formatDurationSeconds(safeStat(target, Statistic.PLAY_ONE_MINUTE) / 20L);
            case "%statistic_damage_dealt%" -> ColorUtil.formatNumber(safeStat(target, Statistic.DAMAGE_DEALT) / 10.0);
            case "%statistic_damage_taken%" -> ColorUtil.formatNumber(safeStat(target, Statistic.DAMAGE_TAKEN) / 10.0);
            case "%holostats_kdr%" -> {
                int k = safeStat(target, Statistic.PLAYER_KILLS);
                int d = safeStat(target, Statistic.DEATHS);
                double kd = d <= 0 ? k : (double) k / d;
                yield String.format(Locale.US, "%.2f", kd);
            }
            default -> {

                if (token.startsWith("%holostats_")) {
                    if (token.contains("winrate")) yield "0.0%";
                    if (token.contains("kdr")) yield "0.00";
                    yield "0";
                }
                yield null;
            }
        };
    }

    private static int safeStat(OfflinePlayer target, Statistic stat) {
        try {
            return target.getStatistic(stat);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public Component render(String template, Context ctx) {
        String resolved = resolveString(template, ctx);
        return parseRich(resolved);
    }

    public Component parseRich(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        String mm = ColorUtil.legacyToMiniMessage(raw);
        MiniMessage parser = MiniMessage.builder()
                .tags(TagResolver.builder()
                        .resolver(TagResolver.standard())
                        .resolver(headTagResolver())
                        .resolver(spriteTagResolver())
                        .build())
                .build();
        return parser.deserialize(mm).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private TagResolver headTagResolver() {
        return TagResolver.resolver("head", (args, ctx) -> {
            String name = args.hasNext() ? args.pop().value() : "Steve";
            return Tag.selfClosingInserting(buildHeadComponent(name));
        });
    }

    private TagResolver spriteTagResolver() {
        return TagResolver.resolver("sprite", (args, ctx) -> {
            String first = args.hasNext() ? args.pop().value() : "items";
            String second = args.hasNext() ? args.pop().value() : "";
            String atlas;
            String sprite;
            if (second.isEmpty()) {
                atlas = "minecraft:blocks";
                sprite = first;
            } else {
                atlas = first.contains(":") ? first : "minecraft:" + first;
                sprite = second.contains(":") ? second : "minecraft:" + second;
            }
            return Tag.selfClosingInserting(buildSpriteComponent(atlas, sprite));
        });
    }

    public Component buildHeadComponent(String rawName) {
        String canonical = skinService.canonicalName(rawName);
        if (!SUPPORTS_OBJECT_COMPONENTS) {
            return Component.text("■");
        }
        try {
            SkinService.SkinData skin = skinService.resolveOrQueue(canonical);
            PlayerHeadObjectContents.Builder builder = ObjectContents.playerHead().hat(true);
            if (skin != null && skin.value() != null && !skin.value().isEmpty()) {
                if (skin.uuid() != null) builder.id(skin.uuid());
                if (skin.name() != null && !skin.name().isEmpty()) builder.name(skin.name());
                if (skin.signature() != null && !skin.signature().isEmpty()) {
                    builder.profileProperty(PlayerHeadObjectContents.property("textures", skin.value(), skin.signature()));
                } else {
                    builder.profileProperty(PlayerHeadObjectContents.property("textures", skin.value()));
                }
            } else {
                builder.name(canonical);
            }
            return Component.object(builder.build());
        } catch (Throwable ignored) {
            return Component.text("■");
        }
    }

    public Component buildSpriteComponent(String atlasKey, String spriteKey) {
        if (!SUPPORTS_OBJECT_COMPONENTS) {
            return Component.text("✦");
        }
        try {
            Key atlas = Key.key(atlasKey);
            Key sprite = Key.key(spriteKey);
            return Component.object(ObjectContents.sprite(atlas, sprite));
        } catch (Throwable ignored) {
            return Component.text("✦");
        }
    }

    public Component buildItemSprite(String itemId) {
        return buildSpriteComponent("minecraft:items", "minecraft:item/" + itemId.toLowerCase(Locale.ROOT));
    }

    public static TextComponent plain(String text) {
        return Component.text(text);
    }
}
